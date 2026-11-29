package at.cwiesner.android.visualtimer.ext.ui.panels

import at.cwiesner.android.visualtimer.ext.ui.common.LevelSlider
import at.cwiesner.android.visualtimer.ext.domain.DIAL_MAX_DRAG_MINUTES
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.cwiesner.android.visualtimer.ext.ExtApplication
import at.cwiesner.android.visualtimer.ext.domain.DeadlineCalculator
import at.cwiesner.android.visualtimer.ext.llm.AiFeatures
import at.cwiesner.android.visualtimer.ext.llm.AiResult
import at.cwiesner.android.visualtimer.ext.settings.AiMode
import at.cwiesner.android.visualtimer.ext.ui.ExtColors
import at.cwiesner.android.visualtimer.ext.ui.duration.DeadlineTimePicker
import at.cwiesner.android.visualtimer.ext.ui.duration.deadlineEpochMillis
import at.cwiesner.android.visualtimer.ext.ui.duration.describeDeadline
import at.cwiesner.android.visualtimer.ext.ui.wheel.HmsWheelPicker
import at.cwiesner.android.visualtimer.ext.ui.wheel.PieTimerView
import kotlinx.coroutines.launch

/** 时长输入模式。 */
private enum class DurationMode(val label: String) {
    Wheel("轮盘"),
    Precise("精确"),
    Deadline("截止时刻"),
}

/**
 * 计时器编辑对话框。
 *
 * 三种设定方式并存，用顶部三个胶囊切换：
 * - **轮盘**：拖动大圆盘设定，最直观
 * - **精确**：时/分/秒三个滚轮
 * - **截止时刻**：选定 DDL 后自动倒推时长
 */
@Composable
fun TimerEditDialog(
    alertProfiles: List<at.cwiesner.android.visualtimer.ext.data.AlertProfile> = emptyList(),
    initialLabel: String = "",
    initialDuration: Long = 60_000L,
    /**
     * 编辑已有计时器时回填它当前绑定的提醒配置。
     *
     * 之前没有这个参数、`alertProfileId` 一律从 null 起步，
     * 于是「改个名字」也会把计时器的提醒配置悄悄清成默认。
     */
    initialAlertProfileId: Long? = null,
    title: String = "新建计时器",
    onDismiss: () -> Unit,
    onConfirm: (label: String, durationMillis: Long, deadlineEpochMillis: Long?, alertProfileId: Long?) -> Unit,
) {
    var label by remember { mutableStateOf(initialLabel) }
    var duration by remember { mutableLongStateOf(initialDuration) }
    var mode by remember { mutableStateOf(DurationMode.Wheel) }
    var alertProfileId by remember { mutableStateOf(initialAlertProfileId) }
    var showAlertPicker by remember { mutableStateOf(false) }

    // ---- AI 估时（Estimator）----
    //
    // 用名称当输入问模型"这件事大概要多久"，估出来的分钟数直接填进 duration，
    // 用户还可以再手动微调。**不覆盖用户已手动设过的值** —— 只有在按按钮时才写。
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiSettings = (context.applicationContext as ExtApplication).settings
    val ai = remember { AiFeatures(aiSettings) }
    var estimating by remember { mutableStateOf(false) }
    var estimateHint by remember { mutableStateOf<String?>(null) }
    // 估时的两个可选依据：只影响本次猜测，不落库（TimerItem 没有这两个字段）。
    var estimateDifficulty by remember { mutableStateOf<Int?>(null) }
    var estimateContext by remember { mutableStateOf("") }
    var showEstimateTuning by remember { mutableStateOf(false) }

    // 用 collectAsState 而不是 LaunchedEffect+局部 state：
    // 后者首帧是 Off（按钮不显示）、协程结束后才变成真值（按钮突然冒出来）——
    // 又是一次闪动，正是用户刚抱怨的问题。
    // SettingsRepo 的底层设置已经是应用级预热的 StateFlow，这里同步就读到缓存值。
    val aiMode by aiSettings.aiMode.collectAsState(initial = AiMode.Off)

    // DDL 模式的状态
    var dateOffset by remember { mutableIntStateOf(0) }
    var hour by remember { mutableIntStateOf(0) }
    var minute by remember { mutableIntStateOf(0) }

    val now = System.currentTimeMillis()
    val deadline = deadlineEpochMillis(dateOffset, hour, minute)
    val deadlineResult = DeadlineCalculator.remainingUntil(
        java.time.Instant.ofEpochMilli(deadline),
        java.time.Instant.ofEpochMilli(now),
    )
    val deadlineValid = deadlineResult is DeadlineCalculator.Result.Ok

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ExtColors.PureBlack,
        titleContentColor = ExtColors.TextPrimary,
        textContentColor = ExtColors.TextSecondary,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("名称（可空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // ⏱ 估一下：用名称问模型"大概要多久"，结果填进 duration。
                // AI 未开启时整行不出现 —— 默认关闭的用户不该看到一个必然失败的按钮。
                if (aiMode != AiMode.Off) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            enabled = !estimating && label.isNotBlank(),
                            onClick = {
                                estimating = true
                                estimateHint = null
                                scope.launch {
                                    when (val r = ai.estimate(label, estimateDifficulty, estimateContext)) {
                                        is AiResult.Ok -> {
                                            // 至少 1 分钟，避免 0 时长
                                            duration = (r.value.toLong() * 60_000L)
                                                .coerceAtLeast(60_000L)
                                            estimateHint = "估了 ${r.value} 分钟，可继续微调"
                                        }
                                        is AiResult.Failed -> estimateHint = r.message
                                    }
                                    estimating = false
                                }
                            },
                        ) {
                            if (estimating) {
                                // 必须同时限宽限高：只给 height 会撑成一个占满行宽的大圆
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text("⏱ 估一下")
                            }
                        }
                        TextButton(onClick = { showEstimateTuning = !showEstimateTuning }) {
                            Text(if (showEstimateTuning) "难度/背景 ▴" else "难度/背景 ▾")
                        }
                        estimateHint?.let {
                            Text(
                                it,
                                fontSize = 11.sp,
                                color = ExtColors.TextDim,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (showEstimateTuning) {
                        // 难度为空表示「没标注」，与拆解/估时列表的语义一致
                        LevelSlider(
                            label = "难度",
                            help = "越高，模型会留更多余量",
                            value = estimateDifficulty ?: 3,
                            enabled = !estimating,
                            onChange = { i ->
                                estimateDifficulty = if (i == estimateDifficulty) null else i
                            },
                        )
                        OutlinedTextField(
                            value = estimateContext,
                            onValueChange = { estimateContext = it },
                            label = { Text("背景 / 理由（可空）", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // 模式切换
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DurationMode.entries.forEach { m ->
                        ModeChip(
                            text = m.label,
                            selected = mode == m,
                            modifier = Modifier.weight(1f),
                        ) { mode = m }
                    }
                }

                // 警报配置
                val currentProfile = alertProfiles.firstOrNull { it.id == alertProfileId }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ExtColors.Surface)
                        .clickable { showAlertPicker = true }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = if (currentProfile != null) {
                            "提醒：" + currentProfile.name
                        } else {
                            "提醒：默认（点击选择）"
                        },
                        fontSize = 13.sp,
                        color = ExtColors.TextSecondary,
                    )
                }

                when (mode) {
                    DurationMode.Wheel -> {
                        PieTimerView(
                            totalMillis = duration,
                            remainingMillis = duration,
                            running = false,
                            onDurationChange = { duration = it },
                            modifier = Modifier.fillMaxWidth(),
                            maxMinutes = DIAL_MAX_DRAG_MINUTES,
                            stepMinutes = 0.5f,
                        )
                    }

                    DurationMode.Precise -> {
                        HmsWheelPicker(
                            totalMillis = duration,
                            onTotalChange = { if (it > 0) duration = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }


                    DurationMode.Deadline -> {
                        DeadlineTimePicker(
                            dateOffsetDays = dateOffset,
                            hour = hour,
                            minute = minute,
                            onDateChange = { dateOffset = it },
                            onHourChange = { hour = it },
                            onMinuteChange = { minute = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = if (deadlineValid) {
                                "目标 " + describeDeadline(dateOffset, hour, minute) +
                                    " · 剩余 " + DeadlineCalculator.formatRemaining(
                                        (deadlineResult as DeadlineCalculator.Result.Ok)
                                            .remainingMillis,
                                    )
                            } else {
                                "目标时刻已过，请重新选择"
                            },
                            fontSize = 13.sp,
                            color = if (deadlineValid) ExtColors.Primary else ExtColors.Red,
                        )
                    }
                }

                // 底部汇总
                Text(
                    text = when (mode) {
                        DurationMode.Deadline ->
                            if (deadlineValid) "倒计时 " + DeadlineCalculator.formatRemaining(
                                (deadlineResult as DeadlineCalculator.Result.Ok).remainingMillis,
                            ) else "—"
                        else -> "时长 " + DeadlineCalculator.formatRemaining(duration)
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = ExtColors.TextPrimary,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = mode != DurationMode.Deadline || deadlineValid,
                onClick = {
                    when (mode) {
                        DurationMode.Deadline -> {
                            val remain = (deadlineResult as DeadlineCalculator.Result.Ok)
                                .remainingMillis
                            onConfirm(label.trim(), remain, deadline, alertProfileId)
                        }
                        else -> onConfirm(label.trim(), duration, null, alertProfileId)
                    }
                },
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )

    if (showAlertPicker) {
        AlertProfilePickerDialog(
            profiles = alertProfiles,
            selectedId = alertProfileId,
            onDismiss = { showAlertPicker = false },
            onSelect = { alertProfileId = it },
        )
    }
}

@Composable
private fun ModeChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) ExtColors.PrimaryDim else ExtColors.Surface)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) ExtColors.TextPrimary else ExtColors.TextSecondary,
        )
    }
}

/** 新建 / 重命名面板。 */
@Composable
fun PanelNameDialog(
    initialName: String = "",
    title: String = "新建面板",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ExtColors.PureBlack,
        titleContentColor = ExtColors.TextPrimary,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("面板名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * DDL 创建第一步：只选截止时刻。
 *
 * 为什么单独一个对话框，而不是复用 [TimerEditDialog] 的「截止时刻」模式：
 * 用户从菜单点「新建截止时刻」时，DDL 是**唯一目标**，不该先让他面对
 * 轮盘 / 精确 / 截止时刻三选一 —— 那是「加计时器」的通用入口。
 * 两个入口共用第二步 [DeadlineLeadTimeDialog] 和同一套落库逻辑。
 *
 * **改名说明**：本函数原名 `DeadlineDialog`，它的 `onConfirm` 传出去只是
 * 「选好的截止时刻」，真正落库发生在第二步之后。`showDeadline` 这个开关
 * 曾经全工程零个 `= true`（入口是死代码），顺带把函数名改成语义更准确的
 * `DeadlineEntryDialog`，避免下次又有人在里面找「创建」逻辑。
 */
@Composable
fun DeadlineEntryDialog(
    onDismiss: () -> Unit,
    onConfirm: (label: String, deadlineEpochMillis: Long) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var dateOffset by remember { mutableIntStateOf(0) }
    var hour by remember { mutableIntStateOf(0) }
    var minute by remember { mutableIntStateOf(0) }

    val now = System.currentTimeMillis()
    val deadline = deadlineEpochMillis(dateOffset, hour, minute)
    val result = DeadlineCalculator.remainingUntil(
        java.time.Instant.ofEpochMilli(deadline),
        java.time.Instant.ofEpochMilli(now),
    )
    val valid = result is DeadlineCalculator.Result.Ok

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ExtColors.PureBlack,
        titleContentColor = ExtColors.TextPrimary,
        title = { Text("倒计时到某个时刻") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("名称（可空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DeadlineTimePicker(
                    dateOffsetDays = dateOffset,
                    hour = hour,
                    minute = minute,
                    onDateChange = { dateOffset = it },
                    onHourChange = { hour = it },
                    onMinuteChange = { minute = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (valid) {
                        "剩余 " + DeadlineCalculator.formatRemaining(
                            (result as DeadlineCalculator.Result.Ok).remainingMillis,
                        ) + " · 目标 " + describeDeadline(dateOffset, hour, minute)
                    } else {
                        "目标时刻已过"
                    },
                    fontSize = 13.sp,
                    color = if (valid) ExtColors.Primary else ExtColors.Red,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(label.trim(), deadline) },
            ) { Text("开始") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 警报配置选择器。
 *
 * 列出所有提醒配置，每条用波形条展示节奏 —— 用户不需要记「交响乐/心跳」
 * 这类名字，看图形就能分辨。
 */
@Composable
fun AlertProfilePickerDialog(
    profiles: List<at.cwiesner.android.visualtimer.ext.data.AlertProfile>,
    selectedId: Long?,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ExtColors.PureBlack,
        titleContentColor = ExtColors.TextPrimary,
        title = { Text("选择提醒方式") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                profiles.forEach { profile ->
                    val selected = profile.id == selectedId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) ExtColors.PrimaryDim else ExtColors.Surface)
                            .clickable { onSelect(profile.id); onDismiss() }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            profile.name,
                            fontSize = 13.sp,
                            color = ExtColors.TextPrimary,
                        )
                        at.cwiesner.android.visualtimer.ext.ui.alerts.VibrationWaveform(
                            pattern = profile.vibrationPattern,
                            modifier = Modifier.fillMaxWidth(),
                            height = 20.dp,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}