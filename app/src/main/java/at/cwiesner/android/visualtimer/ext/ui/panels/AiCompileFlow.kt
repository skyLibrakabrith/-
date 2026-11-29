package at.cwiesner.android.visualtimer.ext.ui.panels

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import at.cwiesner.android.visualtimer.ext.data.AppDatabase
import at.cwiesner.android.visualtimer.ext.llm.TodoGroup
import kotlinx.coroutines.launch

/**
 * 「🧠 整理念头」流程的状态。
 *
 * 两步：先输入碎片念头（[AiCompileDialog]），再排序 + 估时（[CompileReviewDialog]）。
 * 中间要跨两次对话框保存结果，所以需要一个能被组合层持有的状态对象。
 *
 * ## 为什么抽出来
 *
 * 同一套流程有两个入口：
 * - 首页的「🧠 整理念头」按钮
 * - 面板页「加计时器」的 AI 懒人版，判定结果是**多步流程**时也走这里
 *
 * 以前这套状态（`showCompileDialog` / `compileGroups` / `compilePanelId`）写在
 * `PanelsScreen` 内部，首页要用就只能复制一份 —— 而"复制一份流程"正是这个项目
 * 历史上出过 bug 的模式（两条路径各自分叉，一条忘了写 locked / 提醒行）。
 */
@Stable
internal class AiCompileFlow {
    /** 第 1 步：输入碎片念头的对话框是否打开。 */
    var dialogOpen by mutableStateOf(false)

    /** 第 1 步的结果；非 null 表示第 2 步（排序 + 估时）该显示。 */
    var groups by mutableStateOf<List<TodoGroup>?>(null)

    /** 第 1 步时所在的面板 —— 第 2 步建序列要用它，不能重新读「当前面板」。 */
    var panelId by mutableStateOf<Long?>(null)

    /** 直接打开并带上已经判定好的分组（懒人版走这条）。 */
    fun openWith(groups: List<TodoGroup>, panelId: Long?) {
        dialogOpen = false
        this.groups = groups
        this.panelId = panelId
    }

    /** 打开输入框（首页按钮走这条）。 */
    fun openInput(panelId: Long?) {
        this.panelId = panelId
        dialogOpen = true
    }
}

@Composable
internal fun rememberAiCompileFlow(): AiCompileFlow = remember { AiCompileFlow() }

/**
 * 渲染整理念头的两步对话框，并在确认后建序列。
 *
 * @param currentPanelId 第 1 步打开时所在的面板（会被记进 [AiCompileFlow.panelId]）
 * @param onSequenceCreated 建好序列后回调，调用方自己去打开序列编辑器
 */
@Composable
internal fun AiCompileFlowHost(
    flow: AiCompileFlow,
    db: AppDatabase,
    currentPanelId: Long?,
    toast: (String) -> Unit,
    onSequenceCreated: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()

    AiCompileOverlay(
        visible = flow.dialogOpen,
        panelId = currentPanelId,
        onDismiss = { flow.dialogOpen = false },
        onApply = { groups ->
            flow.dialogOpen = false
            flow.groups = groups
            flow.panelId = currentPanelId
        },
    )

    CompileReviewOverlay(
        groups = flow.groups,
        onDismiss = { flow.groups = null },
        onConfirm = { orderedSteps ->
            val pid = flow.panelId ?: currentPanelId
            flow.groups = null
            scope.launch {
                // 序列的 sortOrder 由 host 自己查（调用方不必再传一份序列列表）
                val existing = db.sequenceDao().observeAllOnce().filter { it.panelId == pid }
                val seqId = createSequenceFromCompileSteps(
                    db = db,
                    fallbackPanelId = pid,
                    steps = orderedSteps,
                    existingSequences = existing,
                    toast = toast,
                )
                onSequenceCreated(seqId)
            }
        },
    )
}
