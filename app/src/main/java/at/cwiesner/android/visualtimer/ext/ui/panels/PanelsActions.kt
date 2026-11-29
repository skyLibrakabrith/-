package at.cwiesner.android.visualtimer.ext.ui.panels

import at.cwiesner.android.visualtimer.ext.data.AppDatabase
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
