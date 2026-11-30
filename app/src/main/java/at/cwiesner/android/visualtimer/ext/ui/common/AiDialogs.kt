package at.cwiesner.android.visualtimer.ext.ui.common

import at.cwiesner.android.visualtimer.ext.domain.AiDialogDraft
import at.cwiesner.android.visualtimer.ext.settings.SettingsRepo
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.cwiesner.android.visualtimer.ext.ExtApplication
import at.cwiesner.android.visualtimer.ext.llm.AiFeatures
import at.cwiesner.android.visualtimer.ext.llm.AiResult
import at.cwiesner.android.visualtimer.ext.llm.TodoStep
import at.cwiesner.android.visualtimer.ext.settings.AiMode
import kotlinx.coroutines.launch

/**
 * AI 功能共用的「先问一句话，再拿到结构化结果」对话框。
 *
 * 三个入口（拆解 / 估时 / 整理念头）的交互骨架完全一样：
 * 输入框 → 点按钮 → loading → 成功给预览 / 失败给人话。
 * 所以抽成一个通用的 [AiPromptDialog]，各功能只提供提示语和结果渲染。
 *
 * **关键设计：成功时不直接落库，而是先给用户看一眼**。
 * 模型（尤其本地 4B）输出不一定靠谱，直接写进数据库等事故。
 *
 * @param title 对话框标题
 * @param hint 输入框提示语
 * @param actionLabel 确认按钮文字（如「拆解」）
 * @param run 实际调用；返回 [AiResult]
 * @param renderPreview 成功后的预览渲染
 * @param onApply 用户确认采用的回调
 */
@Composable
fun <T> AiPromptDialog(
    title: String,
    hint: String,
    actionLabel: String,
    run: suspend (AiFeatures, String, AiTuning) -> AiResult<T>,
    renderPreview: @Composable (T) -> Unit,
    onApply: (T) -> Unit,
    onDismiss: () -> Unit,
    /** 是否显示「颗粒度 / 难度 / 背景」这组高级选项。估时这类不需要。 */
    showTuning: Boolean = false,
    /** 输入框预填内容（例如从已有计时器拆解时把它当前的名字带进来）。 */
    initialInput: String = "",
    /**
     * 草稿键。非空时：打开对话框会恢复上次没提交的内容，
     * 取消/返回会把当前输入存起来。
     *
     * 为什么需要：这些输入往往是当场想到的一堆念头，
     * 点「取消」就全没了、要重打一遍非常痛苦。
     */
    draftKey: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = (context.applicationContext as ExtApplication).settings
    val ai = remember { AiFeatures(settings) }

    var input by remember { mutableStateOf(initialInput) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<T?>(null) }
    var tuning by remember { mutableStateOf(AiTuning()) }

    /**
     * 结果是否已经「采用」。
     *
     * 只用于决定关闭时要不要清草稿：**只有真正采用了**才清。
     * 原来写的是 `if (result != null) ""` —— 于是"生成了结果但不满意、直接取消"
     * 会把用户打的那段字也一起清掉，正是用户说的"字白打了"。
     */
    var applied by remember { mutableStateOf(false) }

    /**
     * 结果是否是**旧参数**算出来的。
     *
     * 改颗粒度/难度/背景时不会（也不该）把结果立刻清掉 —— 用户可能只是想看看
     * 新参数会算出什么。但必须**明确提示**它是旧的，否则用户会拿着旧结果去采用。
     */
    var resultStale by remember { mutableStateOf(false) }

    // ---- 网络慢时的「只是提醒」----
    //
    // 需求原话：「网络卡的时候 AI 可能没办法在 20s 内把数据传到设备，
    // 这个时候直接截停不合适，应该是给个提示」。
    //
    // 所以这里**不中止请求**，只在超过阈值后多显示一行提示；
    // 真正的 HTTP 读取超时被挪到了 10 分钟的硬上限（见 LlmHttpClient）。
    // 用户想停就点「取消」—— 取消**在加载中也必须可用**，否则就被锁死了。
    val slowHintSeconds by settings.aiTimeoutSeconds
        .collectAsState(initial = SettingsRepo.DEFAULT_AI_TIMEOUT_SECONDS)
    var slow by remember { mutableStateOf(false) }
    var requestJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(loading, slowHintSeconds) {
        slow = false
        if (loading) {
            delay(slowHintSeconds * 1000L)
            slow = true
        }
    }

    // 打开时恢复草稿。
    // 放在 LaunchedEffect 里而不是同步读：DataStore 是磁盘读取，只能 suspend。
    // 首帧 input 是 initialInput（可能为空），读到草稿后会替换 —— 这一帧的闪动可以接受，
    // 因为对话框刚弹出、用户还没开始打字。
    LaunchedEffect(draftKey) {
        if (draftKey == null) return@LaunchedEffect
        val saved = runCatching { settings.draftOf(draftKey) }.getOrDefault("")
        // 只有草稿非空、且用户还没开始输入时才覆盖 —— 避免把用户刚敲的字冲掉
        if (saved.isNotBlank() && input.isBlank()) input = saved
    }

    /**
     * 关闭并保存草稿。
     *
     * 三种关闭路径（点外面、点取消、按返回）都走这里，
     * 保证"没提交的输入"一律能留下来。
     */
    fun dismissWithDraft() {
        if (loading) return
        if (draftKey != null) {
            val text = input
            scope.launch {
                // **只有真正采用了结果**才清草稿。
                // 只"生成过但没采用"（不满意 / 改完参数还想再试）时必须保留，
                // 否则用户辛苦打的那段字就白打了。
                // 判据在 domain/AiDialogDraft：只有真正采用过才清
                runCatching { settings.setDraft(draftKey, AiDialogDraft.draftToPersist(applied, text)) }
            }
        }
        onDismiss()
    }

    /**
     * 跑一次 AI 调用。
     *
     * 抽成函数而不是写在按钮的 onClick 里：现在有**两个**入口会触发它
     * （首次生成 / 「重新生成」），逻辑必须完全一致。
     */
    fun runOnce() {
        if (loading || input.isBlank()) return
        loading = true
        error = null
        resultStale = false
        requestJob = scope.launch {
            when (val r = run(ai, input, tuning)) {
                is AiResult.Ok -> result = r.value
                is AiResult.Failed -> {
                    // 失败时保留上一份结果的可用性判断：清掉，避免误采用
                    error = r.message
                    result = null
                }
            }
            loading = false
        }
    }

    // 用 collectAsState 而不是 LaunchedEffect+局部 state：
    // 后者首帧是默认值、协程结束后才变真值 —— 会让内容"先少一块再补上"。
    // settings 底层是应用级预热的 StateFlow，这里同步读到缓存。
    val aiMode by settings.aiMode.collectAsState(initial = AiMode.Off)
    val aiOff = aiMode == AiMode.Off

    AlertDialog(
        onDismissRequest = { dismissWithDraft() },
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (aiOff) {
                    Text(
                        "AI 功能还没开启。去「设置 → AI」选一个模式后再来。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null; result = null },
                    label = { Text(hint) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (showTuning) {
                    LevelSlider(
                        label = "颗粒度",
                        help = "越高拆得越细（1=3~4 步，5=8~12 步）",
                        value = tuning.granularity,
                        enabled = !loading,
                        onChange = {
                            tuning = tuning.copy(granularity = it)
                            if (result != null) resultStale = true
                        },
                    )
                    LevelSlider(
                        label = "难度",
                        help = "越高估时越保守（含启动摩擦、卡壳、返工）",
                        value = tuning.difficulty,
                        enabled = !loading,
                        onChange = {
                            tuning = tuning.copy(difficulty = it)
                            if (result != null) resultStale = true
                        },
                    )
                    OutlinedTextField(
                        value = tuning.context,
                        onValueChange = {
                            tuning = tuning.copy(context = it)
                            if (result != null) resultStale = true
                        },
                        label = { Text("背景 / 理由（可空）") },
                        minLines = 1,
                        maxLines = 3,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            if (slow) "网络较慢，还在等…（可以继续等，也可以取消）" else "思考中…",
                            fontSize = 12.sp,
                        )
                    }
                }

                error?.let {
                    Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                result?.let { r ->
                    Text(
                        if (resultStale) "预览（参数已改，这是**旧参数**的结果）" else "预览（确认后才会写入）",
                        fontSize = 12.sp,
                        color = if (resultStale) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    renderPreview(r)
                }
            }
        },
        confirmButton = {
            // 有结果时提供两个动作：**重新生成**（同一段文字 + 当前参数再算一次）
            // 与 **采用**。改输入文字会清掉结果，回到单按钮的"生成"态。
            val hasResult = result != null
            if (hasResult) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = !loading && !aiOff,
                        onClick = {
                            // 放弃当前结果、按当前参数重算；输入框里的文字原样保留，
                            // 用户不必重打（这正是这个按钮存在的理由）
                            result = null
                            runOnce()
                        },
                    ) { Text("重新生成") }
                    TextButton(
                        enabled = !loading && !aiOff,
                        onClick = {
                            applied = true
                            onApply(result as T)
                        },
                    ) { Text("采用") }
                }
            } else {
                TextButton(
                    enabled = !loading && input.isNotBlank() && !aiOff,
                    onClick = { runOnce() },
                ) { Text(actionLabel) }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    // 取消在加载中也可用：网络慢时用户不该被锁在这个对话框里
                    if (loading) {
                        requestJob?.cancel()
                        loading = false
                    }
                    dismissWithDraft()
                },
            ) { Text("取消") }
        },
    )
}

/**
 * 一次 AI 调用的"旋钮"：颗粒度、难度、背景。
 *
 * 做成不可变 data class 而不是三个独立 state：调用方可以整体传递，
 * 也不会出现"改了颗粒度忘了改难度"这种局部不一致。
 */
data class AiTuning(
    val granularity: Int = 3,
    val difficulty: Int = 3,
    val context: String = "",
)

/**
 * 1–5 的档位选择，用一排小方块表示。
 *
 * 不用 Slider：5 个离散档位用滑块很难点准（手指一滑就跳过一格），
 * 而这里恰恰需要"准确选第 N 档"。点格子没有这个问题。
 */
@Composable
internal fun LevelSlider(
    label: String,
    help: String,
    value: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                "  $value",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { i ->
                val on = i <= value
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (on) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .clickable(enabled = enabled) { onChange(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$i",
                        fontSize = 11.sp,
                        color = if (on) Color.White else Color.Gray,
                    )
                }
            }
        }
        Text(help, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Magic ToDo 的入口：一段话 → 有序阶段。
 *
 * 复用 [AiPromptDialog]，只负责渲染步骤预览。
 */
@Composable
fun AiSplitDialog(
    onDismiss: () -> Unit,
    onApply: (List<TodoStep>) -> Unit,
    /** 预填内容：从已有计时器拆解时，把它当前名称带进来省一次输入。 */
    initialInput: String = "",
    /**
     * 草稿键：没点「拆解」就关掉时把输入存下来，下次打开恢复。
     *
     * 与「整理念头」「加计时器」保持一致 —— 三处都是"一句话换来一个结果"，
     * 只有这里原来不存草稿，取消一次就得重打一遍。
     */
    draftKey: String? = null,
) {
    AiPromptDialog(
        title = "✨ 拆解成阶段",
        hint = "要完成的一件事，例如：写一份实验报告",
        actionLabel = "拆解",
        showTuning = true,
        initialInput = initialInput,
        draftKey = draftKey,
        run = { ai, text, t ->
            ai.split(text, t.granularity, t.difficulty, t.context)
        },
        renderPreview = { steps ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.forEachIndexed { i, s ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${i + 1}. ${s.title}", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${s.minutes} 分钟", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            // 难度用「▮」重复表示，比数字更快看出哪步吃力
                            s.difficulty?.let { d ->
                                Text(
                                    "难" + "▮".repeat(d.coerceIn(1, 5)),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                Text(
                    "合计 ${steps.sumOf { it.minutes }} 分钟",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        onApply = onApply,
        onDismiss = onDismiss,
    )
}

/** Compiler 的入口：一堆碎片念头 → 归类成组。 */
@Composable
fun AiCompileDialog(
    onDismiss: () -> Unit,
    onApply: (List<at.cwiesner.android.visualtimer.ext.llm.TodoGroup>) -> Unit,
    /**
     * 草稿隔离键（通常传当前面板 id）。
     *
     * 按面板分开存，而不是全局一个草稿：用户在 A 面板写了一半的念头，
     * 切到 B 面板再打开对话框，不该看到 A 的内容。
     */
    panelId: Long? = null,
) {
    AiPromptDialog(
        title = "🧠 整理念头",
        hint = "每行一个念头",
        actionLabel = "整理",
        // 没点「整理」就退出时保存输入，下次打开原样恢复
        draftKey = "compile:${panelId ?: 0L}",
        // 这里**不给任何旋钮**：用户此刻手里是一堆混乱念头，
        // 逼他先回答"这堆有多难/拆多细"是过早固化。
        // 难度和背景由模型拆完之后**逐条**给出，用户在下一步的排序界面里改。
        run = { ai, text, _ -> ai.compile(text) },
        renderPreview = { groups ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { g ->
                    Text("【${g.name}】", fontSize = 13.sp,
                        style = MaterialTheme.typography.titleSmall)
                    g.items.forEach { it ->
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("· ${it.title}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                                it.difficulty?.let { d ->
                                    Text("难$d", fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            it.context?.let { c ->
                                Text(c, fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1)
                            }
                        }
                    }
                }
                Text(
                    "确认后进入排序界面，可在那里调顺序、改难度和背景",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        onApply = onApply,
        onDismiss = onDismiss,
    )
}
