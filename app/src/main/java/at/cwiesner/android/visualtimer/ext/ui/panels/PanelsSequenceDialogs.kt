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
import at.cwiesner.android.visualtimer.ext.ui.sequences.StepDraft
import at.cwiesner.android.visualtimer.ext.llm.TodoGroup
import at.cwiesner.android.visualtimer.ext.llm.TodoStep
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
