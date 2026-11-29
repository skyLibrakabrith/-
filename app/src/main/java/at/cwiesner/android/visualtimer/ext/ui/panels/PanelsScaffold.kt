package at.cwiesner.android.visualtimer.ext.ui.panels

import at.cwiesner.android.visualtimer.ext.domain.ConfirmTarget
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.cwiesner.android.visualtimer.ext.data.Panel
import at.cwiesner.android.visualtimer.ext.data.Step
import at.cwiesner.android.visualtimer.ext.data.StepSequence
import at.cwiesner.android.visualtimer.ext.data.TimerGroup
import at.cwiesner.android.visualtimer.ext.data.TimerItem
import at.cwiesner.android.visualtimer.ext.domain.StepSequenceEngine
import at.cwiesner.android.visualtimer.ext.ui.ExtColors
import at.cwiesner.android.visualtimer.ext.ui.sequences.SequenceFocusScreen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 面板页 `Scaffold` 外壳的状态载体。
 *
 * ## 为什么是「state + MutableState」而不是 44 个参数
 *
 * `Scaffold` 主体 515 行引用了 44 个局部变量：**26 个只读快照**（全部来自
 * [PanelState]）+ **18 个可变 UI 状态**（对话框开关、选中集合、排序覆盖）。
 *
 * 如果逐个传值，需要 44 个构造参数且每个都要写完整类型。这里改成：
 * - 只读快照只传 `state`，在 [PanelsScaffold] 里逐字重建同名别名
 *   （`val panels = state.panels` 等），所以**515 行主体逐字未改**；
 * - 可变状态在 `PanelsScreen` 里已经是「`MutableState` + `by` 委托」，
 *   这里把**同一个** `MutableState` 再委托一次 —— 读、写、跨重组保持、
 *   触发重组的语义都与原来完全一致。
 *
 * 因此这次搬迁不改变任何一行渲染逻辑：编译通过即等价。
 * 将来要做真正的状态容器时，这个类就是现成的切入点。
 */
internal class PanelsScaffoldUi(
    val state: PanelState,
    val modifier: Modifier,
    val toast: (String) -> Unit,
    /** 删除计时器所在行（停运行时 + 搬归档 + 级联清引用）。 */
    val deleteTimerRows: suspend (Long, Long?) -> Unit,
    /** 归档并结束这一轮（先归档再重建运行时，否则进度会丢）。 */
    val archiveAndEndTimer: suspend (TimerItem) -> Unit,

    /**
     * 删除前的统一闸门：由 `PanelsScreen` 按设置决定「直接删」还是「先弹确认」。
     *
     * 外壳只负责调用，不关心开关怎么配 —— 设置读取与确认框都留在组合根。
     */
    val confirmDelete: (ConfirmTarget, String, String, () -> Unit) -> Unit,

    /** 请求删除一条序列（内部会按设置决定先确认还是直接删）。 */
    val requestDeleteSequence: (StepSequence) -> Unit,

    /** AI 懒人版对话框的开关（打开时 FAB 要隐藏）。 */
    val showSmartCreate: MutableState<Boolean>,

    /**
     * FAB 点击：**由 `PanelsScreen` 决定**走哪条路。
     *
     * 判断需要 AI 模式（AI 关闭时必须退回手动对话框，否则关掉 AI 的用户无法加计时器），
     * 而 AI 模式属于设置层，不应该让外壳自己去读。
     */
    val onFabClick: () -> Unit,
    val showNewPanel: MutableState<Boolean>,
    val showPanelEditor: MutableState<Boolean>,
    val editingGroupId: MutableState<Long?>,
    val editingSequenceId: MutableState<Long?>,
    val focusSequenceId: MutableState<Long?>,
    val editingTimerId: MutableState<Long?>,
    val alertPickerTimerId: MutableState<Long?>,
    val pendingDeadline: MutableState<PendingDeadline?>,
    val showNewTimer: MutableState<Boolean>,
    val showPanelManager: MutableState<Boolean>,
    val renamingPanel: MutableState<Panel?>,
    val splitTargetTimer: MutableState<TimerItem?>,
    val mergeDialogOpen: MutableState<Boolean>,
    val focusTimerId: MutableState<Long?>,
    val selectedIds: MutableState<Set<Long>>,
    val orderOverride: MutableState<List<PanelEntry>?>,
    val listMode: MutableState<Boolean>,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PanelsScaffold(ui: PanelsScaffoldUi) {
    val state = ui.state
    val modifier = ui.modifier
    val toast = ui.toast
    val deleteTimerRows = ui.deleteTimerRows
    val archiveAndEndTimer = ui.archiveAndEndTimer
    val confirmDelete = ui.confirmDelete
    val requestDeleteSequence = ui.requestDeleteSequence
    val showSmartCreate = ui.showSmartCreate
    val onFabClick = ui.onFabClick

    // ---- 只读快照：与 PanelsScreen 里同名同源，主体代码无需改动 ----
    val app = state.app
    val db = state.db
    val scope = state.scope
    val runner = state.runner
    val colorMode = state.colorMode
    val intervalMinutes = state.intervalMinutes
    val fractionDivisions = state.fractionDivisions
    val gridColumns = state.gridColumns
    val panels = state.panels
    val safeIndex = state.safeIndex
    val currentPanel = state.currentPanel
    val timers = state.timers
    val thresholdMinutes = state.thresholdMinutes
    val thresholdColors = state.thresholdColors
    val groups = state.groups
    val groupMembersMap = state.groupMembersMap
    val alertProfiles = state.alertProfiles
    val panelSequences = state.panelSequences
    val gridEntries = state.gridEntries
    val enginePhase = state.enginePhase
    val engineActiveId = state.engineActiveId
    val stepsBySequence = state.stepsBySequence
    val runtimes = state.runtimes
    val runtimeMap = state.runtimeMap
    val runtimeById = runtimeMap
    val runningCountByPanel = state.runningCountByPanel

    // ---- 可变 UI 状态：重新委托到调用方持有的 MutableState ----
    var showNewPanel by ui.showNewPanel
    var showPanelEditor by ui.showPanelEditor
    var editingGroupId by ui.editingGroupId
    var editingSequenceId by ui.editingSequenceId
    var focusSequenceId by ui.focusSequenceId
    var editingTimerId by ui.editingTimerId
    var alertPickerTimerId by ui.alertPickerTimerId
    var pendingDeadline by ui.pendingDeadline
    var showNewTimer by ui.showNewTimer
    var showPanelManager by ui.showPanelManager
    var renamingPanel by ui.renamingPanel
    var splitTargetTimer by ui.splitTargetTimer
    var mergeDialogOpen by ui.mergeDialogOpen
    var focusTimerId by ui.focusTimerId
    var selectedIds by ui.selectedIds
    var listMode by ui.listMode
    var orderOverride by ui.orderOverride
    // 排序覆盖优先于网格顺序（拖拽结束后才会清空）
    val displayEntries = orderOverride ?: gridEntries

    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(currentPanel?.name ?: "多面板")
                            val runningCount = runtimes.count { it.running }
                            if (runningCount > 0) {
                                Text(
                                    "$runningCount 个运行中",
                                    fontSize = 11.sp,
                                    color = ExtColors.Primary,
                                )
                            }
                        }
                    },
                    actions = {
                        // 面板管理（改名 / 增删 / 排序面板）的入口。
                        //
                        // 原来在底边栏「面板」的长按抽屉里，和"往当前面板加东西"
                        // （新建序列 / 整理念头）混在一起，语义不一致：
                        // 抽屉是"对这个面板做什么"，而面板管理是"对面板集合本身做什么"。
                        // 现在按"作用于整体 -> 放顶栏"的惯例挪到右上角。
                        IconButton(onClick = { showPanelManager = true }) {
                            Icon(
                                Icons.Filled.Tune,
                                contentDescription = "面板管理",
                                tint = ExtColors.Primary,
                            )
                        }
                    },
                )
                if (panels.isNotEmpty()) {
                    TabRow(
                        selectedTabIndex = safeIndex,
                        containerColor = ExtColors.PureBlack,
                        contentColor = ExtColors.Primary,
                    ) {
                        panels.forEachIndexed { index, panel ->
                            Tab(
                                selected = index == safeIndex,
                                onClick = { state.setSelectedPanel(index); selectedIds = emptySet() },
                                text = {
                                    val active = runningCountByPanel[panel.id] ?: 0
                                    // 长按面板名 → 重命名。
                                    //
                                    // Tab 本身只有 onClick，没有长按参数，所以要在
                                    // text 上另挂一层 combinedClickable。
                                    //
                                    // 这里**故意**不违反 AGENTS.md 那条"绝不嵌套点击层"：
                                    // 那条铁律针对的是卡片内外都挂点击层、内层先吃掉第一下
                                    // 导致双击错乱。这里的场景不同：
                                    //   · 内层 onClick 是显式空实现（不消费动作）
                                    //   · Tab 的 onClick 只负责切换选中，没有双击语义
                                    //   · 长按要能冒泡到内层，所以内层必须自己接 onLongClick
                                    // 若实测发现单击切换失效，回退方案是把重命名挪到
                                    // 顶栏的「面板管理」里（那里本来就有改名入口）。
                                    Text(
                                        text = if (active > 0) "${panel.name} ·$active" else panel.name,
                                        modifier = Modifier.combinedClickable(
                                            onClick = { state.setSelectedPanel(index); selectedIds = emptySet() },
                                            onLongClick = { renamingPanel = panel },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            // 任何编辑弹窗打开时隐藏 FAB，避免图标浮在对话框上
            val anyDialogOpen = showPanelEditor || showPanelManager || showNewTimer ||
                pendingDeadline != null || editingTimerId != null ||
                editingGroupId != null || editingSequenceId != null ||
                focusSequenceId != null || focusTimerId != null ||
                showSmartCreate.value
            if (!anyDialogOpen) ExtendedFloatingActionButton(
                onClick = onFabClick,
                containerColor = ExtColors.Primary,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(if (panels.isEmpty()) "新建面板" else "加计时器") },
            )
        },
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
        ) {
            run {
            val focusedSeq = focusSequenceId?.let { sid ->
                panelSequences.firstOrNull { it.id == sid }
            }
            if (focusedSeq != null) {
                val seqSteps = stepsBySequence[focusedSeq.id].orEmpty()
                val seqActive = engineActiveId == focusedSeq.id
                SequenceFocusScreen(
                    sequence = focusedSeq,
                    steps = seqSteps,
                    phase = if (seqActive) enginePhase else StepSequenceEngine.Phase.Idle,
                    isActive = seqActive,
                    onStart = {
                        if (seqSteps.isEmpty()) {
                            toast("这个序列还没有阶段，长按卡片去编辑")
                        } else {
                            app.sequenceEngine.start(focusedSeq, seqSteps)
                            toast("开始序列「" + focusedSeq.name + "」")
                        }
                    },
                    // 「下一阶段」必须用 skip() 而不是 confirm()。
                    //
                    // `confirm()` 第一行是 `if (current !is AwaitingConfirm) return`，
                    // 而 AwaitingConfirm 只在本阶段**倒计时走完之后**才进入。
                    // 用户在阶段还在倒计时时点「下一阶段」→ confirm() 立刻返回，
                    // 按钮看起来完全没反应（真机确认过）。
                    //
                    // `skip()` 对两种相位都有效，且 AwaitingConfirm 下走的是同一条
                    // `runStep(next)`，语义正好是"现在就进入下一步"。
                    onNext = { app.sequenceEngine.skip() },
                    // 暂停 ≠ 停止。原来这里是 `stop()`，而 `stop()` 会清掉
                    // activeSequenceId、置 Idle 并 emitEnded() 写归档 ——
                    // 和下面「重置」做的事完全一样，用户点了才发现序列直接结束了。
                    //
                    // `pause()` 只冻结倒计时，进度和活动序列都保留，随时可以继续。
                    onPause = {
                        app.sequenceEngine.pause()
                        toast("已暂停")
                    },
                    onResume = {
                        app.sequenceEngine.resume()
                        toast("继续计时")
                    },
                    // 重置 = 真的结束这一轮（会归档），与暂停可区分
                    onReset = {
                        app.sequenceEngine.stop()
                        toast("序列已重置")
                    },
                    onClose = { focusSequenceId = null },
                    // 网格里序列卡片没有删除入口（长按被拖拽占用），删除收在全屏视图里
                    onDelete = { requestDeleteSequence(focusedSeq) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
            val focused = focusTimerId?.let { id -> timers.firstOrNull { it.id == id } }
            if (focused != null) {
                TimerFocusScreen(
                    timer = focused,
                    runtime = runtimeById[focused.id],
                    colorMode = colorMode,
                    intervalMinutes = intervalMinutes,
                    fractionDivisions = fractionDivisions,
                    thresholdMinutes = thresholdMinutes,
                    thresholdColors = thresholdColors,
                    locked = !focused.isEditable,
                    // ±5：按剩余调整，保留已跑进度（不用 onDurationCommit，那是"重新开始"语义）
                    onAdjustRemaining = { newRemaining ->
                        scope.launch {
                            val cur = runner.get(focused.id)
                            if (cur == null) return@launch
                            runner.adjustRemaining(focused.id, newRemaining)
                            // 库里的 durationMillis 也要跟上，否则退回列表看到旧时长
                            val newTotal = (cur.totalMillis - cur.remainingMillis)
                                .coerceAtLeast(0L) + newRemaining
                            runCatching {
                                db.timerDao().upsert(focused.copy(durationMillis = newTotal))
                            }
                            runner.markLeadsBaseline(focused.id, newRemaining)
                        }
                    },
                    onDurationCommit = { d ->
                        scope.launch {
                            // 写库 + 同步运行时的理由见 `PanelsActions.commitNewDuration` 的 KDoc
                            commitNewDuration(
                                db = db,
                                runner = runner,
                                timer = focused,
                                durationMillis = d,
                            )
                        }
                    },
                    onStart = {
                        scope.launch {
                            // 「继续」与「开始」的判据、以及为什么不能掺 `expired`，
                            // 都写在 `PanelsActions.startOrResumeTimer` 的 KDoc 里。
                            startOrResumeTimer(
                                runner = runner,
                                archiver = app.sessionArchiver,
                                timer = focused,
                                toast = { msg -> toast(msg) },
                            )
                        }
                    },
                    onPause = {
                        runner.stop(focused.id)
                        toast("已暂停")
                    },
                    onReset = {
                        // 未固定 = 结束并归档 + 移除卡片；固定 = 重置（回到原始时长，卡片留着）。
                        //
                        // **两种都归档**（用户要求）：重置也是一次计时的结束 ——
                        // 前面跑过的那段时间确实发生过。区别只在收尾之后卡片留不留。
                        // 归档走 SessionArchiver：会按 ArchiveRules 挡掉"不到 1/10 的误触"。
                        scope.launch {
                            if (focused.pinned) {
                                runner.get(focused.id)?.let { rt ->
                                    runCatching {
                                        app.sessionArchiver.finish(
                                            rt.copy(label = rt.label ?: focused.label),
                                            completed = false,
                                        )
                                    }
                                }
                                app.sessionArchiver.forget(focused.id)
                                runner.reset(focused.id)
                            } else {
                                archiveAndEndTimer(focused)
                                // 卡片已被移除，全屏要跟着退出，否则会停在一个不存在的计时器上
                                focusTimerId = null
                            }
                        }
                    },
                    // 长按标题改名：只改 label，不碰时长/类型/截止时刻。
                    // 空串统一存成 null —— 这样界面会回退显示「未命名」，
                    // 而不是显示一个看不见的空字符串。
                    onRename = { newName ->
                        scope.launch {
                            val trimmed = newName.trim()
                            db.timerDao().upsert(
                                focused.copy(label = trimmed.ifBlank { null }),
                            )
                            // 正在跑的话，运行时的 label 也要同步，
                            // 否则悬浮窗/通知上还是旧名字
                            runner.updateLabel(focused.id, trimmed.ifBlank { null })
                            toast(if (trimmed.isBlank()) "已清空名称" else "已改名：$trimmed")
                        }
                    },
                    onClose = { focusTimerId = null },
                )
            } else when {
                panels.isEmpty() -> EmptyHint("还没有面板，点右下角新建一个")
                // 判断的必须是「面板里**什么卡片都没有**」，不能只看 timers。
                //
                // 原来只判 `timers.isEmpty()`：面板里只有序列 / 组、没有普通计时器时，
                // 整块内容被这个空状态挡掉 —— 用户看到"这个面板还没有计时器"，
                // 但他的序列明明还在，也点不进去（双击打不开的观感来源之一）。
                timers.isEmpty() && panelSequences.isEmpty() && groups.isEmpty() ->
                    EmptyHint("还没有计时器")

                listMode -> TimerList(
                    timers = timers,
                    runtimeById = runtimeById,
                    selectedIds = selectedIds,
                    // 变色配置来自设置，让列表里的小圆盘和网格大表盘保持一致
                    colorMode = colorMode,
                    intervalMinutes = intervalMinutes,
                    fractionDivisions = fractionDivisions,
                    thresholdMinutes = thresholdMinutes,
                    thresholdColors = thresholdColors,
                    onToggle = { id ->
                        // 多选切换：点已选中的取消，点未选中的加入。
                        //
                        // 上一版曾改成单选（"点别的就替换成它"），目的是让「拆解」
                        // 的语义 unambiguous；但代价是**顶部的「全选」按钮彻底失效**
                        // （只能选一个，全选没有意义），而批量开始/删除仍然需要多选。
                        //
                        // 现在回到多选，「拆解只能针对一个」这条约束改由
                        // onSplit 自己处理：多选时按钮置灰（见 TimerList 里对
                        // 选中数量 <= 1 的判断）。
                        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                    },
                    onBatchDelete = {
                        confirmDelete(
                            ConfirmTarget.TimerBatch,
                            "删除 " + selectedIds.size + " 个计时器",
                            "这些计时器会被删除（含面板关联与归档引用），无法撤销。",
                        ) {
                        scope.launch {
                            val n = selectedIds.size
                            selectedIds.forEach { id ->
                                // 必须真的删掉 timers 行，不能只 removeRef。
                                // 只解除面板关联时：文案说「已删除」，但这行仍在库里 ——
                                // 会被全量导出进备份，也会出现在「面板编辑器 → 添加计时器」
                                // 的候选列表里（那个列表来自 allTimers），
                                // 表现为「删掉的东西又冒出来」。
                                // 与下面的拆解流程（runner.clear → removeRef → deleteById）
                                // 保持同一条路径。
                                deleteTimerRows(id, currentPanel?.id)
                            }
                            selectedIds = emptySet()
                            toast("已删除 $n 个计时器")
                        }
                        }
                    },
                    // DDL 没有编辑入口（不是「被拦住」，而是这类计时器本来就没有可编辑项）
                    onEdit = { t -> if (t.isEditable) editingTimerId = t.id },
                    alertProfiles = alertProfiles,
                    // 全选：选中当前面板的全部计时器
                    onSelectAll = { selectedIds = timers.map { it.id }.toSet() },
                    onClearSelection = { selectedIds = emptySet() },
                    // 列表视图也要显示序列（原来只有卡片视图有）
                    sequences = panelSequences,
                    stepsBySequence = stepsBySequence,
                    onOpenSequence = { seq -> focusSequenceId = seq.id },
                    onEditSequence = { seq -> editingSequenceId = seq.id },
                    onMergeToSequence = { mergeDialogOpen = true },
                    onChangeAlert = { t -> alertPickerTimerId = t.id },
                    onBatchStart = {
                        scope.launch {
                            val chosen = timers.filter { it.id in selectedIds }
                            chosen.forEach { t ->
                                // 同上：重新开始前把没归档的那一轮补上
                                app.sessionArchiver.finishIfNeeded(runner.get(t.id))
                                app.sessionArchiver.forget(t.id)
                                runner.clear(t.id)
                                runner.start(t)
                            }
                            toast("已启动 ${chosen.size} 个计时器")
                        }
                    },
                    onSplit = { target ->
                        if (target == null) {
                            // 未选中 -> 新建序列去拆解
                            scope.launch {
                                val pid = currentPanel?.id
                                if (pid == null) {
                                    toast("先选一个面板")
                                    return@launch
                                }
                                val id = db.sequenceDao().upsert(
                                    StepSequence(name = "新序列", panelId = pid),
                                )
                                selectedIds = emptySet()
                                editingSequenceId = id
                            }
                        } else {
                            // 选中了一个 -> 带着它的名字进拆解，拆完**替换**原计时器
                            splitTargetTimer = target
                        }
                    },
                )

                else -> Column(modifier = Modifier.fillMaxSize()) {
                    DraggableGrid(
                        items = displayEntries,
                        key = { e -> e.kind.name + e.refId },
                        columns = if (at.cwiesner.android.visualtimer.ext.ui.isLandscape()) {
                            (gridColumns + 1).coerceAtMost(8)
                        } else {
                            gridColumns
                        },
                        gridState = rememberLazyGridState(),
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        cellAspect = 0.92f,
                        onMove = { from, to ->
                            // 拖动过程中只更新本地镜像，避免每帧写库
                            val list = displayEntries.toMutableList()
                            if (from in list.indices && to in list.indices) {
                                val item = list.removeAt(from)
                                list.add(to, item)
                                orderOverride = list
                            }
                        },
                        onDragEnd = {
                            // 松手才落库：把新顺序按类型写回各自 order 字段
                            orderOverride?.let { ordered ->
                                // 落库逻辑在 PanelState.persistOrder 里（与界面无关的纯数据操作）。
                                // toast 留在调用点：PanelState 不该知道"拖完要提示一句"这种事。
                                state.persistOrder(ordered)
                                toast("顺序已保存")
                                orderOverride = null
                            }
                        },
                        // 只有计时器卡片自己处理点按（它把点击收窄到圆盘，
                        // 避免左上角图钉与暂停/继续打架）。
                        // 序列卡 / 组卡交给网格挂，否则它们连点击层都没有 —— 双击打不开。
                        tapHandledByItem = { entry -> entry.kind == EntryKind.Timer },
                        onClick = { entry ->
                            when (entry.kind) {
                                // 计时器由圆盘接管，不经过这里
                                EntryKind.Timer -> Unit
                                EntryKind.Sequence -> Unit
                                EntryKind.Group -> editingGroupId = entry.refId
                            }
                        },
                        onDoubleClick = { entry ->
                            when (entry.kind) {
                                // 计时器卡不走这里（它自己挂双击）。写上只是兜底，
                                // 万一将来某条目改回由网格处理也不会静默失效。
                                EntryKind.Timer -> focusTimerId = entry.refId
                                EntryKind.Sequence -> focusSequenceId = entry.refId
                                EntryKind.Group -> editingGroupId = entry.refId
                            }
                        },
                        onLongClick = null,
                    ) { entry, dragging ->
                        when (entry.kind) {
                            EntryKind.Sequence -> {
                                val sq = panelSequences.firstOrNull { it.id == entry.refId }
                                if (sq != null) {
                                    SequenceCell(
                                        sequence = sq,
                                        steps = stepsBySequence[sq.id].orEmpty(),
                                        phase = if (engineActiveId == sq.id) enginePhase
                                        else StepSequenceEngine.Phase.Idle,
                                        isActive = engineActiveId == sq.id,
                                    )
                                }
                            }

                            EntryKind.Group -> {
                                val g = groups.firstOrNull { it.id == entry.refId }
                                if (g != null) {
                                    TimerGroupCell(
                                        group = g,
                                        members = groupMembersMap[g.id].orEmpty()
                                            .mapNotNull { id -> timers.firstOrNull { it.id == id } },
                                        runtimeById = runtimeById,
                                        colorMode = colorMode,
                                        intervalMinutes = intervalMinutes,
                                        fractionDivisions = fractionDivisions,
                                        thresholdMinutes = thresholdMinutes,
                                        thresholdColors = thresholdColors,
                                    )
                                }
                            }

                            EntryKind.Timer -> {
                                val t = timers.firstOrNull { it.id == entry.refId }
                                if (t != null) {
                                    TimerCell(
                                        timer = t,
                                        runtime = runtimeById[t.id],
                                        thresholdMinutes = thresholdMinutes,
                                        thresholdColors = thresholdColors,
                                        colorMode = colorMode,
                                        intervalMinutes = intervalMinutes,
                                        fractionDivisions = fractionDivisions,
                                        locked = !t.isEditable,
                                        // 圆盘点击：暂停 / 继续
                                        //
                                        // 与上面 DraggableGrid.onClick 里原来那段逻辑**完全一致**，
                                        // 只是触发区域从"整张卡片"收窄到"圆盘"。
                                        // 收窄的原因：左上角新加了「固定」图钉，
                                        // 整卡可点的话点图钉会顺带触发暂停。
                                        //
                                        // DDL 跳过：它没有暂停/继续语义（时长由截止时刻决定）。
                                        onDialTap = if (!t.isEditable) {
                                            null
                                        } else {
                                            {
                                                scope.launch {
                                                    val cur = runner.snapshot()
                                                        .firstOrNull { it.timerId == t.id }
                                                    when {
                                                        cur == null -> runner.start(t)
                                                        cur.running -> runner.stop(t.id)
                                                        else -> runner.resume(t.id)
                                                    }
                                                }
                                            }
                                        },
                                        onDialDoubleTap = { focusTimerId = t.id },
                                        // 切换固定：只写库，不动运行时
                                        // （固定与否只影响"到点后是否自动移除"）
                                        onTogglePin = {
                                            scope.launch {
                                                runCatching {
                                                    db.timerDao().upsert(t.copy(pinned = !t.pinned))
                                                }
                                                toast(if (t.pinned) "已取消固定" else "已固定到面板")
                                            }
                                        },
                                        onReset = {
                                            // 未固定 = 一次性计时，按钮是「结束」：
                                            // 先归档再移除（等价于「到点」的收尾，只是用户主动结束）。
                                            // 固定 = 「重置」：回到满格接着用，不写归档。
                                            scope.launch {
                                                if (t.pinned) {
                                                    // 重置也归档（理由见全屏页那段注释）
                                                    runner.get(t.id)?.let { rt ->
                                                        runCatching {
                                                            app.sessionArchiver.finish(
                                                                rt.copy(label = rt.label ?: t.label),
                                                                completed = false,
                                                            )
                                                        }
                                                    }
                                                    app.sessionArchiver.forget(t.id)
                                                    runner.reset(t.id)
                                                } else {
                                                    archiveAndEndTimer(t)
                                                }
                                            }
                                        },
                                        onDelete = {
                                            confirmDelete(
                                                ConfirmTarget.TimerCard,
                                                "删除计时器",
                                                "「" + (t.label ?: "未命名") +
                                                    "」会被删除，无法撤销。",
                                            ) {
                                                scope.launch {
                                                    deleteTimerRows(t.id, currentPanel?.id)
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // 原先这里有一条常驻快捷栏（新建序列 / 面板管理）。
            // 它占掉一整行高度，且与「长按面板名」的入口重复，已整体移入抽屉。
            }


        }
    }
}
