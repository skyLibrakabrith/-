package at.cwiesner.android.visualtimer.ext.ui.panels

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import at.cwiesner.android.visualtimer.ext.ui.sequences.SequenceEditorScreen
import androidx.compose.ui.Modifier
import at.cwiesner.android.visualtimer.ext.ui.common.AiSplitDialog
import at.cwiesner.android.visualtimer.ext.ui.ExtColors
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import at.cwiesner.android.visualtimer.ext.data.AlertProfile
import at.cwiesner.android.visualtimer.ext.ui.sequences.StepDraft
import at.cwiesner.android.visualtimer.ext.llm.TodoGroup
import at.cwiesner.android.visualtimer.ext.llm.TodoStep
import at.cwiesner.android.visualtimer.ext.domain.TimerRuntime
import at.cwiesner.android.visualtimer.ext.data.TimerGroup
import at.cwiesner.android.visualtimer.ext.data.PanelTimerRef
import at.cwiesner.android.visualtimer.ext.data.GroupMember
import at.cwiesner.android.visualtimer.ext.data.Panel
import at.cwiesner.android.visualtimer.ext.data.StepSequence
import at.cwiesner.android.visualtimer.ext.data.Step
import at.cwiesner.android.visualtimer.ext.data.TimerItem
import at.cwiesner.android.visualtimer.ext.ui.common.ConfirmDeleteDialog
import at.cwiesner.android.visualtimer.ext.ui.common.CompileReviewDialog
import at.cwiesner.android.visualtimer.ext.ui.common.AiCompileDialog

/**
 * 面板页上那些**独立小对话框**。
 *
 * ## 为什么能单独成文件
 *
 * `PanelsScreen` 是 1600 行单函数，但里面的对话框块其实是独立的。
 * 逐块统计后可以确认：这些块各自只依赖 1～14 个局部变量
 * （对比：整个 `Scaffold` 主体依赖 48 个）。所以它们能干净地搬出来。
 *
 * ## 约定
 *
 * 每个函数都接收**可空**的"目标值"，内部 null 直接返回。
 * 这样调用点只需要一行，不必再写 `if (xxx != null) { ... }` 包一层 ——
 * 包一层的话搬走没意义（少掉的行数又被 `if` 加回来）。
 *
 * 对话框只负责**界面与输入校验**；写库、toast 这类动作由调用方通过回调注入。
 * 避免这里再依赖 `db` / `scope`，也让每个函数都能一眼看清副作用在哪。
 */

/**
 * 「删除序列」确认框。
 *
 * 之所以要确认而不是像卡片那样画个垃圾桶：网格卡片上的长按已被**拖拽排序**占用，
 * 卡片里也不该再叠点击层（会给 `DraggableGrid` 的手势留破口）。
 */
@Composable
internal fun SequenceDeleteConfirm(
    sequence: StepSequence?,
    onDismiss: () -> Unit,
    onConfirm: (StepSequence) -> Unit,
) {
    if (sequence == null) return
    ConfirmDeleteDialog(
        title = "删除序列",
        text = "「" + sequence.name + "」及其全部阶段会被永久删除，无法撤销。",
        onDismiss = onDismiss,
        onConfirm = { onConfirm(sequence) },
    )
}

/**
 * 重命名面板（长按 TabRow 上的面板名触发）。
 *
 * 空名不接受：面板 Tab 上会变成一片空白，用户再也点不中它。
 */
@Composable
internal fun RenamePanelDialog(
    panel: Panel?,
    onDismiss: () -> Unit,
    onRename: (Panel, String) -> Unit,
) {
    if (panel == null) return
    var text by remember(panel.id) { mutableStateOf(panel.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名面板") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("名称") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = text.trim()
                    if (trimmed.isNotEmpty()) onRename(panel, trimmed)
                    onDismiss()
                },
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 新建面板（只负责取名，建面板+示例计时器由调用方做）。 */
@Composable
internal fun NewPanelNameDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    if (!visible) return
    PanelNameDialog(
        onDismiss = onDismiss,
        onConfirm = { name ->
            onDismiss()
            onCreate(name)
        },
    )
}

/**
 * 列表右侧「提醒类型」选择框。
 *
 * 选中后必须**同时**写库与同步运行时 —— 只写库的话，正在跑的这一次到点
 * 仍按旧配置响（见 `PanelsActions.setTimerAlertProfile`）。
 */
@Composable
internal fun TimerAlertPickerOverlay(
    timer: TimerItem?,
    profiles: List<AlertProfile>,
    onDismiss: () -> Unit,
    onSelect: (TimerItem, Long?) -> Unit,
) {
    if (timer == null) return
    AlertProfilePickerDialog(
        profiles = profiles,
        selectedId = timer.alertProfileId,
        onDismiss = onDismiss,
        onSelect = { profileId -> onSelect(timer, profileId) },
    )
}

/**
 * 组编辑器（长按组卡片进入）。
 *
 * `occupiedBy`（某个计时器已被哪些**其他**组占用）在内部算：
 * 它只依赖 `allGroupMembers` + `groups`，留在调用点会让那 10 行 `remember` 无处安放。
 */
@Composable
internal fun GroupEditorOverlay(
    group: TimerGroup?,
    allGroupMembers: List<GroupMember>,
    groups: List<TimerGroup>,
    candidateTimers: List<TimerItem>,
    memberIds: Set<Long>,
    onDismiss: () -> Unit,
    onSave: (TimerGroup, String, Set<Long>) -> Unit,
    onDelete: (TimerGroup) -> Unit,
) {
    if (group == null) return
    val occupied = remember(allGroupMembers, groups, group.id) {
        val nameById = groups.associate { it.id to it.name }
        val map = mutableMapOf<Long, String>()
        allGroupMembers.forEach { m ->
            if (m.groupId != group.id) {
                nameById[m.groupId]?.let { map[m.timerId] = it }
            }
        }
        map
    }
    GroupEditorDialog(
        group = group,
        candidateTimers = candidateTimers,
        memberIds = memberIds,
        occupiedBy = occupied,
        onDismiss = onDismiss,
        onSave = { gname, ids -> onSave(group, gname, ids) },
        onDelete = { onDelete(group) },
    )
}

/**
 * 面板管理对话框。
 *
 * 每个面板的 (成员数, 运行中数) 在内部算 —— 只依赖 `allRefs` + `runtimeMap`。
 */
@Composable
internal fun PanelManagerOverlay(
    visible: Boolean,
    panels: List<Panel>,
    allRefs: List<PanelTimerRef>,
    runtimeMap: Map<Long, TimerRuntime>,
    onDismiss: () -> Unit,
    onOpen: (Panel) -> Unit,
    onEdit: (Panel) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Panel, String) -> Unit,
    onDelete: (Panel) -> Unit,
) {
    if (!visible) return
    val counts = remember(allRefs, runtimeMap) {
        allRefs.groupBy { it.panelId }.mapValues { (_, refs) ->
            refs.size to refs.count { runtimeMap[it.timerId]?.running == true }
        }
    }
    PanelManagerDialog(
        panels = panels,
        counts = counts,
        onDismiss = onDismiss,
        onOpen = onOpen,
        onEdit = onEdit,
        onCreate = onCreate,
        onRename = onRename,
        onDelete = onDelete,
    )
}

/**
 * AI 编译器第 1 步：碎片念头 → 阶段草稿。
 *
 * 三步流程：拆（只给标题/难度/背景）→ 排（用户调顺序）→ 估（对最终顺序估时）。
 * **必须先排再估**：顺序变化会让时长完全不同（先查资料再写 vs 先写再补资料，摩擦差很多）。
 */
@Composable
internal fun AiCompileOverlay(
    visible: Boolean,
    panelId: Long?,
    onDismiss: () -> Unit,
    onApply: (List<TodoGroup>) -> Unit,
) {
    if (!visible) return
    AiCompileDialog(
        onDismiss = onDismiss,
        // 草稿按面板分开存：没点「整理」就退出，下次打开原样恢复
        panelId = panelId,
        onApply = onApply,
    )
}

/** AI 编译器第 2/3 步：排序 + 估时确认。 */
@Composable
internal fun CompileReviewOverlay(
    groups: List<TodoGroup>?,
    onDismiss: () -> Unit,
    onConfirm: (List<StepDraft>) -> Unit,
) {
    if (groups == null) return
    CompileReviewDialog(
        groups = groups,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/**
 * 「合并为序列」对话框：给合并结果起个名字。
 *
 * `chosen` 由调用方按**当前列表顺序**取好传进来 —— 合并结果的阶段顺序
 * 就是用户看到的顺序，这里不再排序。
 */
@Composable
internal fun MergeToSequenceDialog(
    visible: Boolean,
    chosen: List<TimerItem>,
    defaultName: String,
    onDismiss: () -> Unit,
    onConfirm: (List<TimerItem>, String) -> Unit,
) {
    if (!visible) return
    var mergeName by remember { mutableStateOf(defaultName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("合并为序列") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = mergeName,
                    onValueChange = { mergeName = it },
                    label = { Text("序列名称") },
                    singleLine = true,
                )
                Text(
                    "将合并 ${chosen.size} 个计时器为 ${chosen.size} 个阶段。",
                    fontSize = 13.sp,
                    color = ExtColors.TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm(chosen, mergeName.trim().ifBlank { "合并的序列" })
                },
            ) { Text("合并") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 「✨ 拆解」：把一个计时器拆成阶段序列（AI）。 */
@Composable
internal fun AiSplitOverlay(
    timer: TimerItem?,
    onDismiss: () -> Unit,
    onApply: (TimerItem, List<TodoStep>) -> Unit,
) {
    if (timer == null) return
    AiSplitDialog(
        onDismiss = onDismiss,
        // 预填原计时器的名字，用户不用重打一遍
        initialInput = timer.label ?: "",
        onApply = { steps -> onApply(timer, steps) },
    )
}

/**
 * 序列编辑器（全屏页，长按序列块进入）。
 *
 * 注意：它**不是**对话框，而是整屏覆盖。调用点仍然保留
 * `if (editingSeq != null) { …; return }` 的早返回语义 ——
 * 因为"编辑器打开时不渲染面板主体"这件事只有调用点知道。
 */
@Composable
internal fun SequenceEditorOverlay(
    sequence: StepSequence?,
    steps: List<Step>,
    onDismiss: () -> Unit,
    onSave: (StepSequence, String, Long, List<StepDraft>) -> Unit,
) {
    if (sequence == null) return
    SequenceEditorScreen(
        sequence = sequence,
        steps = steps,
        onDismiss = onDismiss,
        onSave = { name, timeout, stepDrafts -> onSave(sequence, name, timeout, stepDrafts) },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * 编辑已有计时器（列表模式 / 长按卡片）。
 *
 * 把 `timer` 回传给调用方，避免对话框闭包捕获外部变量 ——
 * 那个 lambda 可能在下一次重组后才执行。
 */
@Composable
internal fun ExistingTimerEditor(
    timer: TimerItem?,
    alertProfiles: List<AlertProfile>,
    onDismiss: () -> Unit,
    onConfirm: (TimerItem, String, Long, Long?, Long?) -> Unit,
) {
    if (timer == null) return
    TimerEditDialog(
        alertProfiles = alertProfiles,
        initialLabel = timer.label ?: "",
        initialDuration = timer.durationMillis,
        initialAlertProfileId = timer.alertProfileId,
        title = "编辑计时器",
        onDismiss = onDismiss,
        onConfirm = { label, duration, deadlineEpoch, alertProfileId ->
            onConfirm(timer, label, duration, deadlineEpoch, alertProfileId)
        },
    )
}

/**
 * 新建普通计时器 / DDL 第一步（选截止时刻）。
 *
 * 「选了截止时刻」表示用户走的是 DDL 两步流程，**转交第二步**的分支
 * 留在调用点 —— 那属于流程编排，不是这个对话框的职责。
 */
@Composable
internal fun NewTimerDialog(
    visible: Boolean,
    alertProfiles: List<AlertProfile>,
    onDismiss: () -> Unit,
    onConfirm: (String, Long, Long?, Long?) -> Unit,
) {
    if (!visible) return
    TimerEditDialog(
        alertProfiles = alertProfiles,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/**
 * DDL 两步流程的**第二步**：选提前提醒档位。
 *
 * 第一步（选截止时刻）由 [NewTimerDialog] 或菜单入口完成；选了截止时刻后
 * 调用方写 `pendingDeadline`，随后渲染本对话框。
 */
@Composable
internal fun DdlLeadTimeOverlay(
    deadlineEpochMillis: Long?,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
) {
    if (deadlineEpochMillis == null) return
    val remaining = (deadlineEpochMillis - System.currentTimeMillis()).coerceAtLeast(1000L)
    DeadlineLeadTimeDialog(
        remainingMillis = remaining,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}
