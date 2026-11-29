package at.cwiesner.android.visualtimer.ext.ui.panels

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import at.cwiesner.android.visualtimer.ext.data.AlertProfile
import at.cwiesner.android.visualtimer.ext.data.TimerItem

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
