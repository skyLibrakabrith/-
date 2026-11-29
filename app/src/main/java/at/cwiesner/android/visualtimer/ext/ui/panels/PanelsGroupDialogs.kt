package at.cwiesner.android.visualtimer.ext.ui.panels

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import at.cwiesner.android.visualtimer.ext.domain.TimerRuntime
import at.cwiesner.android.visualtimer.ext.data.TimerGroup
import at.cwiesner.android.visualtimer.ext.data.PanelTimerRef
import at.cwiesner.android.visualtimer.ext.data.GroupMember
import at.cwiesner.android.visualtimer.ext.data.Panel
import at.cwiesner.android.visualtimer.ext.data.TimerItem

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
