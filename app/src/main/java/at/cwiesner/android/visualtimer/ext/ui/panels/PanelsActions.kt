package at.cwiesner.android.visualtimer.ext.ui.panels

import at.cwiesner.android.visualtimer.ext.data.AppDatabase
import at.cwiesner.android.visualtimer.ext.data.Panel
import at.cwiesner.android.visualtimer.ext.data.AlertProfile
import at.cwiesner.android.visualtimer.ext.llm.TodoStep
import at.cwiesner.android.visualtimer.ext.domain.DeadlineCalculator
import at.cwiesner.android.visualtimer.ext.data.PanelTimerRef
import at.cwiesner.android.visualtimer.ext.domain.DeadlineCreator
import at.cwiesner.android.visualtimer.ext.domain.PanelRunner
import at.cwiesner.android.visualtimer.ext.domain.TimerRuntime
import at.cwiesner.android.visualtimer.ext.domain.SessionArchiver
import at.cwiesner.android.visualtimer.ext.data.TimerKind
import at.cwiesner.android.visualtimer.ext.data.TimerItem
import at.cwiesner.android.visualtimer.ext.data.Step
import at.cwiesner.android.visualtimer.ext.data.StepSequence
import at.cwiesner.android.visualtimer.ext.data.saveAndGetId
import at.cwiesner.android.visualtimer.ext.domain.StepSequenceEngine
import at.cwiesner.android.visualtimer.ext.ui.sequences.StepDraft

/**
 * 面板页里「写数据 / 同步引擎」这类**业务动作**。
 *
 * ## 为什么单独一个文件
 *
 * 这些逻辑原来整段写在 `PanelsScreen` 的 `@Composable` 回调 lambda 里
 * （`onSave = { ... scope.launch { 40 行 DB 级联 + 引擎同步 + toast } }`）。
 * 后果有三个：
 *
 * 1. 那个 Composable 已经有 1741 行，业务逻辑混在布局代码里极难读；
 * 2. `scope.launch` 里的 DB 操作无法单测（Composable 在 JVM 里跑不起来）；
 * 3. 同样的写库序列容易被下次改动时抄一份到别处。
 *
 * 抽成 `suspend fun` 之后，界面层只负责「什么时候调」，不关心「怎么落库」。
 *
 * ## 为什么放在 `ui/panels/` 而不是 `domain/`
 *
 * 这些动作的入参是**界面层的草稿类型**（`StepDraft`），且总要配一句 toast 文案。
 * 放进 `domain/` 会让纯领域层反过来依赖 UI 类型。等将来草稿类型下沉到 domain，
 * 这个文件可以整体搬过去。
 */

/**
 * 保存序列编辑器的结果：更新序列 → 重建步骤 → 同步引擎。
 *
 * ## 三个必须保持的细节（都是踩过的坑）
 *
 * 1. **用 `saveAndGetId` 而不是裸 `@Upsert`**
 *    Room 的 `@Upsert` 在「更新已有行」分支返回 -1，拿它当 `seqId` 写步骤会产生
 *    `sequenceId = -1` 的孤儿步骤，界面上表现为「阶段不见了」。
 * 2. **批量 `insertSteps` 而不是循环 `upsertStep`**
 *    `Step.id` 默认 0，循环 upsert 会互相覆盖，保存后只剩最后一个阶段。
 * 3. **落库后要同步引擎**
 *    引擎 `start()` 时把步骤拷贝进了私有字段，之后不再重读，所以会出现
 *    「卡片显示 3 个阶段、悬浮窗还是 2 个」。`updateSteps` 按 `step.id` 认人，
 *    保留当前阶段进度，不会重新开始序列。
 *
 * @param sequence 被编辑的序列（保留其 id 与 panelId）
 * @param fallbackPanelId 序列自己没有 panelId 时用当前面板兜底
 * @param onStepsWritten 步骤落库之后、引擎同步之前调用。
 *   调用点在这里做「关闭编辑器 + 重读步骤」——顺序不能挪到引擎同步之后，
 *   否则卡片上的阶段数会短暂显示旧值。
 * @return 落库后的序列 id；调用方可忽略
 */
internal suspend fun saveSequenceWithSteps(
    db: AppDatabase,
    engine: StepSequenceEngine,
    sequence: StepSequence,
    fallbackPanelId: Long?,
    name: String,
    timeoutMillis: Long,
    stepDrafts: List<StepDraft>,
    onStepsWritten: () -> Unit,
    toast: (String) -> Unit,
): Long {
    val seqId = db.sequenceDao().saveAndGetId(
        sequence.copy(
            name = name,
            timeoutMillis = timeoutMillis,
            panelId = sequence.panelId ?: fallbackPanelId,
        ),
    )

    // 先清空旧步骤再批量插入：编辑可能删除/重排阶段
    db.sequenceDao().steps(seqId).forEach { db.sequenceDao().deleteStep(it.id) }
    db.sequenceDao().insertSteps(
        stepDrafts.mapIndexed { idx, d ->
            Step(
                sequenceId = seqId,
                durationMillis = d.durationMillis,
                label = d.label.ifBlank { null },
                order = idx,
                // AI 拆解带来的两个属性要一起落库，否则界面改完顺序就丢了
                difficulty = d.difficulty,
                context = d.context,
            )
        },
    )

    // 关闭编辑器 + 重读步骤（否则退回面板时卡片上的阶段数/总时长是旧的）
    onStepsWritten()

    // 引擎同步：只在「正在跑的就是这个序列」时才需要
    if (engine.activeSequenceId == seqId) {
        runCatching { engine.updateSteps(db.sequenceDao().steps(seqId)) }
    }

    toast("序列「" + name + "」已保存，" + stepDrafts.size + " 个阶段")
    return seqId
}

/**
 * 保存「编辑已有计时器」对话框的结果：写库 → 同步运行时 → toast。
 *
 * ## 为什么这里不能 `runner.clear()`
 *
 * 原来无条件 `runner.clear(id)` 把**整条运行时删掉**：正在跑的倒计时归零、
 * 正在响的提醒被 acknowledge —— 用户只是改了个名字，计时器却被重置了。
 *
 * 现在按情况处理：
 * - 运行时不存在 → 什么都不用做（下次 start 会从库里取新值）
 * - 时长没变 → 只同步 label / alertProfileId（悬浮窗、通知、卡片标题都读运行时）
 * - 时长真变了 → 换上新的 total 并作废「到点」结论，但**保留 running**
 *
 * ## DDL 的类型与截止时刻必须原样保留
 *
 * 之前这里无条件写 `kind = Countdown`：一旦从列表里编辑一个「locked 迁移后
 * 仍为 false」的旧 DDL，它就静默退化成了普通倒计时。
 */
internal suspend fun saveEditedTimer(
    db: AppDatabase,
    runner: PanelRunner,
    timer: TimerItem,
    label: String,
    durationMillis: Long,
    deadlineEpochMillis: Long?,
    alertProfileId: Long?,
    toast: (String) -> Unit,
) {
    val keepDeadline = timer.kind == TimerKind.Deadline
    db.timerDao().upsert(
        timer.copy(
            label = label.ifBlank { null },
            durationMillis = durationMillis,
            alertProfileId = alertProfileId,
            kind = if (keepDeadline) TimerKind.Deadline else TimerKind.Countdown,
            deadlineEpochMillis = if (keepDeadline) timer.deadlineEpochMillis else deadlineEpochMillis,
            locked = keepDeadline && timer.locked,
        ),
    )

    val cur = runner.get(timer.id)
    if (cur != null) {
        val newDeadline = timer.deadlineEpochMillis
        val durationChanged = !keepDeadline && cur.totalMillis != durationMillis
        if (keepDeadline && newDeadline != null) {
            // DDL：终点由截止时刻决定，运行时里那份 deadlineEpochMillis
            // 才是 tick 实际用的值，不同步就还是按旧时刻走
            if (cur.deadlineEpochMillis != newDeadline) {
                val nowMs = System.currentTimeMillis()
                runner.replaceDeadline(timer.id, newDeadline, nowMs)
                runner.markLeadsBaseline(timer.id, (newDeadline - nowMs).coerceAtLeast(0L))
            }
        } else if (durationChanged) {
            runner.replaceTotal(timer.id, durationMillis)
            // 新的剩余时长下，已经过去的提前提醒档位要立刻标掉，
            // 否则第一次 tick 会把一串档位同时触发
            runner.markLeadsBaseline(timer.id, durationMillis)
        }
        runner.updateLabel(timer.id, label.ifBlank { null })
        // 提醒配置也可能在这里被改（对话框里有选择器）
        runner.updateAlertProfile(timer.id, alertProfileId)
    }

    toast("已保存：" + label.ifBlank { "未命名" })
}

/**
 * 面板页「新建普通计时器」：落库 → 挂到当前面板末尾 → toast。
 *
 * 只处理**普通倒计时**。DDL 的两步流程（先选截止时刻、再选提前提醒）
 * 在 `pendingDeadline` 分支里，不经过这里。
 *
 * @return 新建的计时器 id
 */
internal suspend fun createCountdownTimer(
    db: AppDatabase,
    panelId: Long,
    label: String,
    durationMillis: Long,
    alertProfileId: Long?,
    toast: (String) -> Unit,
): Long {
    val timerId = db.timerDao().upsert(
        TimerItem(
            label = label.ifBlank { null },
            durationMillis = durationMillis,
            alertProfileId = alertProfileId,
            kind = TimerKind.Countdown,
        ),
    )
    val existing = db.panelDao().refsOf(panelId)
    db.panelDao().upsertRefs(
        listOf(
            PanelTimerRef(panelId = panelId, timerId = timerId, order = existing.size),
        ),
    )
    toast(
        "已添加：" + (label.ifBlank { "未命名" }) + " · " +
            DeadlineCalculator.formatRemaining(durationMillis),
    )
    return timerId
}

/**
 * 把选中的计时器合并成一个新序列（每个计时器 → 一个阶段）。
 *
 * ## 顺序不能换
 *
 * 1. 先建序列与阶段
 * 2. **再**删除原计时器（`deleteTimer`）
 * 3. 最后刷新步骤、清空选中、打开新序列
 *
 * 先删会让 `chosen` 里的 `durationMillis` / `label` 失效（它们从计时器读）。
 *
 * ## 为什么用 `insertSteps` 而不是循环 `upsertStep`
 *
 * `Step.id` 默认 0，循环 upsert 会互相覆盖，最后只剩一个阶段。
 *
 * @param deleteTimer 删一条计时器（含级联清理与归档），由调用方提供 ——
 *   它是 `PanelsScreen` 里的局部 `suspend fun`，捕获了运行时与归档器。
 * @param onStepsChanged 步骤落库后的刷新信号（重读 steps 表）
 * @param onCreated 新序列建好后回调（调用方用它打开编辑器）
 */
internal suspend fun mergeTimersIntoSequence(
    db: AppDatabase,
    panelId: Long,
    existingSequences: List<StepSequence>,
    timers: List<TimerItem>,
    name: String,
    deleteTimer: suspend (Long, Long?) -> Unit,
    onStepsChanged: () -> Unit,
    onCreated: (Long) -> Unit,
    toast: (String) -> Unit,
) {
    val seqId = db.sequenceDao().upsert(
        StepSequence(
            name = name,
            panelId = panelId,
            sortOrder = (existingSequences.maxOfOrNull { it.sortOrder } ?: -1) + 1,
        ),
    )
    db.sequenceDao().insertSteps(
        timers.mapIndexed { idx, t ->
            Step(
                sequenceId = seqId,
                durationMillis = t.durationMillis,
                label = t.label,
                order = idx,
            )
        },
    )
    // 原计时器被序列取代（必须在读取完它们的时长/名字之后）
    timers.forEach { t -> deleteTimer(t.id, panelId) }
    onStepsChanged()
    toast("已合并 ${timers.size} 个阶段")
    onCreated(seqId)
}

/**
 * 列表视图的「✨ 拆解」：把一个已有计时器拆成序列，原计时器被移除。
 *
 * 与 [mergeTimersIntoSequence] 方向相反（那是多个计时器 → 一个序列）。
 *
 * ## 用 `insertSteps` 批量插入（理由：性能，不是"循环会丢数据"）
 *
 * 一次事务内插完所有阶段，比循环 `upsertStep`（N 次单条事务）快得多。
 *
 * 注：这里原来写的理由是「循环 `upsertStep` 会 INSERT OR REPLACE、只剩最后一个阶段」——
 * 那条结论**已被证伪**（Room 生成的是 `nullif(?, 0)`，id=0 绑 NULL 走自增，
 * 不存在覆盖）。详见 `AppDatabase.insertSteps` 的 KDoc。
 *
 * ## 顺序
 *
 * 先建序列与阶段，**再**删原计时器，然后刷新步骤 / 清选中 / 打开新序列。
 */
internal suspend fun splitTimerIntoSequence(
    db: AppDatabase,
    panelId: Long,
    timer: TimerItem,
    steps: List<TodoStep>,
    existingSequences: List<StepSequence>,
    deleteTimer: suspend (Long, Long?) -> Unit,
    onStepsChanged: () -> Unit,
    onCreated: (Long) -> Unit,
    toast: (String) -> Unit,
) {
    val seqId = db.sequenceDao().upsert(
        StepSequence(
            name = timer.label ?: "拆解结果",
            panelId = panelId,
            sortOrder = (existingSequences.maxOfOrNull { it.sortOrder } ?: -1) + 1,
        ),
    )
    db.sequenceDao().insertSteps(
        steps.mapIndexed { idx, s ->
            Step(
                sequenceId = seqId,
                durationMillis = s.minutes * 60_000L,
                label = s.title.ifBlank { null },
                order = idx,
                difficulty = s.difficulty,
                context = s.context,
            )
        },
    )
    // 原计时器被序列取代：停掉运行时并移出面板，再彻底删掉这一行。
    // 只 removeRef 会留下孤儿行（面板里看不到但仍在库里）。
    deleteTimer(timer.id, panelId)
    onStepsChanged()
    toast("已拆成 ${steps.size} 阶段的序列")
    onCreated(seqId)
}

/**
 * AI 编译器第 3 步：「排序 + 估时」确认后，把结果建成一个序列。
 *
 * ## 这里用 `upsertStep` 循环（**已核实是安全的**）
 *
 * 与 [splitTimerIntoSequence] 的批量 `insertSteps` 不同，但两者都正确：
 * 循环 `upsertStep` 只是 N 次单条事务，慢一些，不会丢数据。
 *
 * 曾经有一版注释说"循环会只剩最后一个阶段"，那是**错误的**（已用 Room 生成代码
 * 证伪：`INSERT ... VALUES (nullif(?, 0), ...)`，id=0 绑 NULL 走自增）。
 * 所以这里不做"顺手修改"，避免在没有充分理由的情况下改变已工作的路径。
 */
internal suspend fun createSequenceFromCompileSteps(
    db: AppDatabase,
    fallbackPanelId: Long?,
    steps: List<StepDraft>,
    existingSequences: List<StepSequence>,
    toast: (String) -> Unit,
): Long {
    val seqId = db.sequenceDao().upsert(
        StepSequence(
            // StepDraft 里叫 label（和 Step.label 对齐），不是 title
            name = steps.firstOrNull()?.label?.takeIf { it.isNotBlank() }
                ?.let { "整理：$it" } ?: "整理结果",
            panelId = fallbackPanelId,
            sortOrder = (existingSequences.maxOfOrNull { it.sortOrder } ?: -1) + 1,
        ),
    )
    steps.forEachIndexed { idx, d ->
        db.sequenceDao().upsertStep(
            Step(
                sequenceId = seqId,
                durationMillis = d.durationMillis,
                label = d.label.ifBlank { null },
                order = idx,
                difficulty = d.difficulty,
                context = d.context,
            ),
        )
    }
    toast("已生成序列，共 ${steps.size} 步，可在这里调整顺序")
    return seqId
}

/**
 * 全屏页中央按钮：**继续**还是**开始**？
 *
 * ## 判据只看 `running`，不能掺 `expired`
 *
 * `expired`（到过点，历史事实）在暂停后**仍为 true**，而
 * `isOverdue`（`expired && running`）此时为 false。
 *
 * 这里的语义只是「有没有可以继续的进度」：
 * - 暂停中的（**包括已超时后又暂停的**）→ `resume`，保留进度
 * - 从未开始过的 → `start`（会重建运行时，等于开新的一轮）
 *
 * 如果用 `expired` 判断，会出现「已超时 → 暂停 → 点中央按钮」落到
 * `clear() + start()` = **重置**，和网格上同一操作给出相反结果。
 *
 * ## 走 `start` 之前必须先归档
 *
 * `start` 会重建整个运行时，上一轮没归档的进度会直接丢掉。
 * `finishIfNeeded` 是幂等的，重复调用安全。
 */
internal suspend fun startOrResumeTimer(
    runner: PanelRunner,
    archiver: SessionArchiver,
    timer: TimerItem,
    toast: (String) -> Unit,
) {
    val cur = runner.snapshot().firstOrNull { it.timerId == timer.id }
    if (shouldResumeInsteadOfStart(cur)) {
        runner.resume(timer.id)
        toast("继续计时")
    } else {
        archiver.finishIfNeeded(runner.get(timer.id))
        archiver.forget(timer.id)
        runner.clear(timer.id)
        runner.start(timer)
        toast("开始计时")
    }
}

/**
 * 全屏页改时长（拖圆盘 / 精确输入）后提交。
 *
 * ## 必须同步运行时
 *
 * 原来这里只写库：列表读 `timer.durationMillis`（库）→ 显示新时长，
 * 而网格/继续计时读 `runtime.remainingMillis`（内存旧值）→ 还是旧时长。
 * 用户看到的是「全屏改成 26 分钟，继续后仍是 15 分钟，但列表里是 26 分钟」。
 *
 * `replaceTotal` 换上新时长、回落到「未开始」态、清掉 `firedLeads` ——
 * 旧时长下判过的「到点」和已响的提醒都作废，正是改时长该有的语义。
 */
internal suspend fun commitNewDuration(
    db: AppDatabase,
    runner: PanelRunner,
    timer: TimerItem,
    durationMillis: Long,
) {
    db.timerDao().upsert(timer.copy(durationMillis = durationMillis))
    runner.replaceTotal(timer.id, durationMillis)
    // 改完不该马上被连响一串提前提醒：按新剩余量重设基线
    runner.markLeadsBaseline(timer.id, durationMillis)
}

/**
 * 中央按钮应该走「继续」而不是「开始」吗？
 *
 * 判据只有一条：**运行时存在且当前没在跑**（= 暂停中）。
 *
 * 刻意**不看 `expired`**：`expired` 是「曾经到过点」的历史事实，暂停后仍为 true。
 * 若用它判断，「已超时 → 暂停 → 点中央按钮」会落到 `start()`（= 重置），
 * 和网格上同一操作给出相反结果 —— 这是历史上真实发生过的 bug。
 *
 * 抽成纯函数是为了能单测：`startOrResumeTimer` 需要 `PanelRunner` +
 * `SessionArchiver` 两个有状态的协作对象，而判据本身只依赖一个运行时快照。
 */
internal fun shouldResumeInsteadOfStart(current: TimerRuntime?): Boolean =
    current != null && !current.running

/**
 * 换提醒类型：**写库 + 同步运行时**。
 *
 * 只写库不够 —— 到点时的振动/闪烁/声音按**运行时里的** `alertProfileId`
 * 去查 `AlertProfile`，不同步的话正在跑的这一次仍按旧配置响
 * （用户改完发现没变，会以为选择没保存）。
 *
 * @return 用于 toast 的显示名（找不到配置时是「默认」）
 */
internal suspend fun setTimerAlertProfile(
    db: AppDatabase,
    runner: PanelRunner,
    timer: TimerItem,
    profileId: Long?,
    profiles: List<AlertProfile>,
    toast: (String) -> Unit,
) {
    db.timerDao().upsert(timer.copy(alertProfileId = profileId))
    runner.updateAlertProfile(timer.id, profileId)
    val name = profiles.firstOrNull { it.id == profileId }?.name ?: "默认"
    toast("提醒已设为：" + name)
}

/**
 * 面板页 DDL 两步流程的**第二步**：按选好的提前提醒档位真正落库并开始计时。
 *
 * 实际写库（locked=true → 挂面板 → `startUntil` → 提醒行 → `attachLeadMinutes`
 * → `markLeadsBaseline`）全在 `DeadlineCreator.createDeadline` ——
 * 首页「创建 DDL」也走同一份实现，两个入口不会各自分叉。
 *
 * 这里只保留面板页特有的部分：取 `now`、以及**用户可见的 toast 文案**。
 *
 * @param leads 提前提醒档位（分钟）；空表示不设提醒
 */
internal suspend fun createDdlWithLeads(
    db: AppDatabase,
    runner: PanelRunner,
    panelId: Long,
    label: String,
    deadlineAt: Long,
    alertProfileId: Long?,
    leads: List<Long>,
    toast: (String) -> Unit,
) {
    DeadlineCreator.createDeadline(
        db = db,
        runner = runner,
        panelId = panelId,
        label = label,
        deadlineAt = deadlineAt,
        leads = leads,
        alertProfileId = alertProfileId,
        now = System.currentTimeMillis(),
    )
    // 保留原来的 toast 文案：用户可见行为不变
    toast(
        if (leads.isEmpty()) "DDL 已创建并开始计时（未设提前提醒）"
        else "DDL 已创建并开始计时，${leads.size} 个提前提醒",
    )
}

/**
 * 删除面板时，哪些序列需要「解除归属」？
 *
 * ## 为什么单独抽出来
 *
 * 原实现用的是调用方作用域里的 `panelSequences` —— 那是**当前选中面板**的序列。
 * 结果：删掉任何一个面板，都会把当前面板的序列一并摘钩（`panelId = null`），
 * 表现为「删掉别的面板，这个面板的序列全消失」；序列行还在库里，但界面上
 * 再也找不到入口。
 *
 * 判据其实只有一句 `filter { it.panelId == 目标面板 }`，抽成纯函数后可以单测，
 * 不必依赖 Compose / 数据库。
 */
internal fun sequencesToUnhook(
    allSequences: List<StepSequence>,
    deletedPanelId: Long,
): List<StepSequence> = allSequences.filter { it.panelId == deletedPanelId }

/**
 * 确保至少有一个面板，返回要用的面板 id。
 *
 * 首页「整理念头」需要一个面板来挂序列；但新装用户可能一个面板都没有。
 * 这时**静默建一个默认面板**，而不是弹「先建一个面板」把用户挡回去 ——
 * 用户此刻的意图是"整理念头"，不是"管理面板"。
 *
 * 已有面板时直接返回第一个，不新建。
 */
internal suspend fun ensureDefaultPanel(db: AppDatabase): Long {
    val existing = db.panelDao().observeAllOnce()
    existing.firstOrNull()?.let { return it.id }
    return db.panelDao().upsert(Panel(name = "默认面板", sortOrder = 0))
}
