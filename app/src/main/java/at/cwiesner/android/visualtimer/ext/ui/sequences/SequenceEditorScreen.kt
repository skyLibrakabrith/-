package at.cwiesner.android.visualtimer.ext.ui.sequences

import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import at.cwiesner.android.visualtimer.ext.ui.common.LevelSlider
import at.cwiesner.android.visualtimer.ext.settings.AiMode
import at.cwiesner.android.visualtimer.ext.llm.AiResult
import at.cwiesner.android.visualtimer.ext.llm.AiFeatures
import at.cwiesner.android.visualtimer.ext.ExtApplication
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.Timer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.cwiesner.android.visualtimer.ext.data.Step
import at.cwiesner.android.visualtimer.ext.data.StepSequence
import at.cwiesner.android.visualtimer.ext.domain.DeadlineCalculator
import at.cwiesner.android.visualtimer.ext.ui.common.AiSplitDialog
import at.cwiesner.android.visualtimer.ext.ui.duration.DurationSlider

/**
 * 编辑器里的一条阶段草稿。
 *
 * 不再用 `Pair<String, Long>`：AI 拆解会给出 difficulty 与 context，
 * 用 Pair 就只能把它们丢掉。换成具名类之后，
 * 加字段也只改构造点，不会牵动一堆解构声明。
 *
 * @property difficulty 1–5；null = 没标注
 * @property context 背景/理由；null = 没写
 */
data class StepDraft(
    val label: String,
    val durationMillis: Long,
    val difficulty: Int? = null,
    val context: String? = null,
)

/**
 * 序列编辑器：名称 + 超时时长 + 有序步骤列表。
 *
 * 步骤用 [DurationSlider] 选时长，列表内可增删、可上下移动。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SequenceEditorScreen(
    sequence: StepSequence,
    steps: List<Step>,
    onDismiss: () -> Unit,
    onSave: (name: String, timeoutMillis: Long, steps: List<StepDraft>) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 全部以 sequence.id 为 key —— 否则切换到另一个序列时，
    // remember 会沿用上一个序列的草稿，保存出来内容就串了
    var name by remember(sequence.id) { mutableStateOf(sequence.name) }
    var timeout by remember(sequence.id) { mutableLongStateOf(sequence.timeoutMillis) }
    var timeoutEnabled by remember(sequence.id) {
        mutableStateOf(sequence.timeoutMillis > 0L)
    }
    var draft by remember(sequence.id) {
        mutableStateOf(
            steps.map {
                StepDraft(
                    label = it.label ?: "",
                    durationMillis = it.durationMillis,
                    difficulty = it.difficulty,
                    context = it.context,
                )
            },
        )
    }
    var showAddStep by remember { mutableStateOf(false) }
    // 正在编辑的条目下标（null = 没有）。入口是**长按条目**：
    // 行内右侧已经有 ⏱ / ✨ / ↑ / ↓ / 🗑 五个图标，再塞一个 ✏️ 会挤；
    // 而点击条目本身要留给将来的"跳到这一步"之类的动作。
    var editingIndex by remember(sequence.id) { mutableStateOf<Int?>(null) }
    // 要「再拆解」的那一条在 draft 里的下标；null = 没有正在拆的条目。
    // 这是**条目上的 ✨**（把某一条换成几条），
    // 与已删除的「整体拆解」按钮不同：那个是往末尾追加。
    var splitTargetIndex by remember(sequence.id) { mutableStateOf<Int?>(null) }

    // ---- 单条阶段的 AI 估时 ----
    //
    // 原来只能靠 CompileReviewDialog 一次估**整张列表**；序列编辑器里改完某一条的
    // 名称/难度/背景之后，没有任何办法只重估这一条。这里补上「⏱」：
    // 带上该条自己的难度与背景问模型，只回填它的时长。
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiSettings = (context.applicationContext as ExtApplication).settings
    val ai = remember { AiFeatures(aiSettings) }
    val aiMode by aiSettings.aiMode.collectAsState(initial = AiMode.Off)
    var estimatingIndex by remember(sequence.id) { mutableStateOf<Int?>(null) }
    var estimateHint by remember(sequence.id) { mutableStateOf<String?>(null) }

    // ---- 未保存修改的自动草稿 ----
    //
    // 编辑器是整屏的，切到别的标签时组合被销毁、`remember` 全丢。
    // 26 个阶段的序列重排一次很痛，所以把当前编辑状态**持续写入 DataStore 草稿**；
    // 下次打开这个序列时如果发现有草稿，弹窗问「恢复 / 丢弃」。
    //
    // 注意：草稿只在「保存」后才清 —— 用户仍要点保存才算改完，符合"草稿"语义。
    val draftKey = remember(sequence.id) { SequenceDraftCodec.keyOf(sequence.id) }
    var pendingDraft by remember(sequence.id) {
        mutableStateOf<SequenceDraftSnapshot?>(null)
    }
    // 是否允许自动保存。读草稿/询问期间必须关掉，否则会拿初始值把草稿覆盖掉。
    var autosaveArmed by remember(sequence.id) { mutableStateOf(false) }

    LaunchedEffect(sequence.id) {
        val saved = runCatching { aiSettings.draftOf(draftKey) }.getOrDefault("")
        val snap = SequenceDraftCodec.decode(saved)
        if (snap == null) {
            autosaveArmed = true          // 没有草稿：直接进入正常编辑
        } else {
            pendingDraft = snap           // 有草稿：先问用户
        }
    }

    // 有变化就存（600ms 防抖：连续打字/拖滑杆不会每次都写盘）
    LaunchedEffect(autosaveArmed, name, timeout, timeoutEnabled, draft) {
        if (!autosaveArmed) return@LaunchedEffect
        delay(600)
        val snap = SequenceDraftCodec.snapshotOf(
            name = name,
            timeoutMillis = timeout,
            timeoutEnabled = timeoutEnabled,
            steps = draft,
        )
        runCatching { aiSettings.setDraft(draftKey, SequenceDraftCodec.encode(snap)) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("序列名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("启用超时", style = MaterialTheme.typography.labelLarge)
                Text(
                    if (timeoutEnabled) "超时后界面转红色强调（仍不会自动跳步）" else "不设超时，只有正计时",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = timeoutEnabled, onCheckedChange = { timeoutEnabled = it })
        }
        if (timeoutEnabled) {
            DurationSlider(
                durationMillis = if (timeout > 0) timeout else 30_000L,
                onDurationChange = { timeout = it },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    "阶段（${draft.size} 个）· 长按条目可编辑",
                    style = MaterialTheme.typography.titleSmall,
                )
                // 预计总时长：增删阶段 / 拆解追加后立刻重算，用户能马上看到总时长变化。
                // 草稿为空时显示「合计 —」，而不是「合计 0s」
                Text(
                    describeDraftTotal(draft),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // 这里原来还有一个「✨ 拆解」按钮（把一段话拆成阶段、追加到草稿末尾）。
                // 已去掉：它与**列表视图**的「✨ 拆解」功能重复（都是"把一件事拆成阶段"），
                // 用户在两处看到同名入口会以为是两回事。
                //
                // 保留下方每个阶段条目上的「✨」——那是**再拆解某一步**
                // （把"写报告"拆成"查数据/画图/写正文"），把某一条换成几条，
                // 语义与"追加"完全不同，不重复。
                TextButton(onClick = { showAddStep = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("添加")
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (draft.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "还没有阶段，点「添加」新建一个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(draft) { index, item ->
                        // 长按条目 → 编辑（名称/时长/难度/背景）。
                        // 行内的 IconButton 会自己消费点击，所以图标区不会被这层长按抢走。
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { editingIndex = index },
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${index + 1}. " + (item.label.ifBlank { "未命名" }),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            DeadlineCalculator.formatRemaining(item.durationMillis),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        item.difficulty?.let { d ->
                                            Text(
                                                "难" + "▮".repeat(d.coerceIn(1, 5)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    // 背景：一行小字，没有就不占位
                                    item.context?.let { c ->
                                        Text(
                                            c,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                // 再拆解：把这一条再交给 AI 拆成几个更细的阶段。
                                //
                                // 为什么需要：Compiler 生成的条目是「模型认为的一步」，
                                // 但用户看到之后常会发现某一条本身还是太大（例如
                                // 「撰写实验报告初稿」其实包含查数据、画图、写正文）。
                                // 之前只有一个全局「拆解」按钮，它只能往末尾**追加**，
                                // 对"这一条太粗"无能为力 —— 用户得删掉它再手动重来。
                                //
                                // 这个按钮把**这一条**交给 AI，拆完用它产出的若干条
                                // **替换**原条目（位置不变），顺序也就自然接上了。
                                if (aiMode != AiMode.Off) {
                                    IconButton(
                                        enabled = estimatingIndex == null && item.label.isNotBlank(),
                                        onClick = {
                                            estimatingIndex = index
                                            estimateHint = null
                                            scope.launch {
                                                val r = ai.estimate(
                                                    item.label,
                                                    item.difficulty,
                                                    item.context,
                                                )
                                                if (r is AiResult.Ok) {
                                                    val ms = (r.value.toLong() * 60_000L)
                                                        .coerceAtLeast(60_000L)
                                                    draft = draft.toMutableList().also {
                                                        it[index] = it[index]
                                                            .copy(durationMillis = ms)
                                                    }
                                                    estimateHint = "第 ${index + 1} 条估了 ${r.value} 分钟"
                                                } else if (r is AiResult.Failed) {
                                                    estimateHint = r.message
                                                }
                                                estimatingIndex = null
                                            }
                                        },
                                    ) {
                                        if (estimatingIndex == index) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                Icons.Filled.Timer,
                                                contentDescription = "AI 估这一条的时长",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { splitTargetIndex = index },
                                ) {
                                    Icon(
                                        Icons.Filled.AutoAwesome,
                                        contentDescription = "再拆解这一步",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                // 上下移动：AI 给的顺序只是建议，用户调顺序是这条流程的关键一步。
                                // 用两个小按钮而不是拖拽 —— 拖拽在这个列表里容易误触，
                                // 而"上移一格"本来就更精确。
                                IconButton(
                                    enabled = index > 0,
                                    onClick = {
                                        draft = draft.toMutableList().also {
                                            val tmp = it[index]; it[index] = it[index - 1]; it[index - 1] = tmp
                                        }
                                    },
                                ) {
                                    Icon(
                                        Icons.Filled.KeyboardArrowUp,
                                        contentDescription = "上移",
                                        tint = if (index > 0) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                    )
                                }
                                IconButton(
                                    enabled = index < draft.lastIndex,
                                    onClick = {
                                        draft = draft.toMutableList().also {
                                            val tmp = it[index]; it[index] = it[index + 1]; it[index + 1] = tmp
                                        }
                                    },
                                ) {
                                    Icon(
                                        Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "下移",
                                        tint = if (index < draft.lastIndex) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        draft = draft.toMutableList().also { it.removeAt(index) }
                                    },
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除阶段")
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(
                onClick = {
                    // 「取消」= 丢弃这次的修改：草稿一并清掉，下次打开看到的是库里的版本
                    autosaveArmed = false
                    scope.launch { runCatching { aiSettings.setDraft(draftKey, "") } }
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            ) { Text("取消") }
            Button(
                onClick = {
                    // 落库了，草稿就没用了（否则下次打开会问"要不要恢复旧版本"）
                    autosaveArmed = false
                    scope.launch { runCatching { aiSettings.setDraft(draftKey, "") } }
                    onSave(
                        name.trim().ifBlank { "未命名序列" },
                        if (timeoutEnabled) timeout.coerceAtLeast(5_000L) else 0L,
                        draft,
                    )
                },
                enabled = draft.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text("保存") }
        }
    }

    // 发现未保存的修改：问用户恢复还是丢弃（用户选择的交互方式）
    pendingDraft?.let { snap ->
        AlertDialog(
            onDismissRequest = { /* 必须明确选一个：点外面不关闭 */ },
            title = { Text("发现未保存的修改") },
            text = {
                Text(
                    "这个序列上次有改动没保存" +
                        if (snap.steps.size != draft.size) {
                            "（当时有 ${snap.steps.size} 个阶段）"
                        } else {
                            ""
                        } + "。要恢复吗？",
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        name = snap.name
                        timeout = snap.timeoutMillis
                        timeoutEnabled = snap.timeoutEnabled
                        draft = SequenceDraftCodec.stepsOf(snap)
                        pendingDraft = null
                        autosaveArmed = true
                    },
                ) { Text("恢复") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDraft = null
                        autosaveArmed = true
                        scope.launch { runCatching { aiSettings.setDraft(draftKey, "") } }
                    },
                ) { Text("丢弃") }
            },
        )
    }

    if (showAddStep) {
        StepEditDialog(
            onDismiss = { showAddStep = false },
            // 新建：难度默认 3（滑条只有 1–5，没有"未标注"这一档）
            initial = null,
            onConfirm = { label, duration, difficulty, ctx ->
                showAddStep = false
                draft = draft + StepDraft(
                    label = label,
                    durationMillis = duration,
                    difficulty = difficulty,
                    context = ctx.ifBlank { null },
                )
            },
        )
    }

    // 长按编辑某一条：按下标定位（StepDraft 是 data class，内容相同的两条会 equals，
    // 用对象去找会改错行 —— 这个坑在删除路径上已经踩过）
    val editIdx = editingIndex
    if (editIdx != null && editIdx in draft.indices) {
        StepEditDialog(
            initial = draft[editIdx],
            onDismiss = { editingIndex = null },
            onConfirm = { label, duration, difficulty, ctx ->
                editingIndex = null
                draft = draft.replaceStepDraft(
                    editIdx,
                    StepDraft(
                        label = label,
                        durationMillis = duration,
                        difficulty = difficulty,
                        context = ctx.ifBlank { null },
                    ),
                )
            },
        )
    }

    // 再拆解某一条：拆完**替换**那一格，位置不变。
    //
    // 这是序列编辑器里**唯一**的拆解入口（原来还有一个"整体拆解、追加到末尾"的按钮，
    // 与列表视图的「✨ 拆解」功能重复，已删除）。
    // 语义是"这条太粗了，再细一点"：把某一条换成几条，不是往末尾加。
    //
    // 用下标而不是条目对象来标识目标：StepDraft 是 data class，两个内容完全相同的
    // 条目会 equals，用它去找会删错行。
    val splitIdx = splitTargetIndex
    if (splitIdx != null && splitIdx in draft.indices) {
        val target = draft[splitIdx]
        AiSplitDialog(
            onDismiss = { splitTargetIndex = null },
            initialInput = target.label,
            // 按"序列 + 条目下标"隔离：拆解 A 条时打了一半取消，拆 B 条不该看到 A 的字
            draftKey = "split:s" + sequence.id + ":i" + splitIdx,
            onApply = { subSteps ->
                splitTargetIndex = null
                if (subSteps.isEmpty()) return@AiSplitDialog
                // 原条目的难度/背景作为兜底：模型没给就沿用父条目的
                // （父条目的背景往往正是"这件事为什么难"的关键信息，丢掉可惜）
                val replacements = subSteps.map {
                    StepDraft(
                        label = it.title,
                        durationMillis = it.minutes * 60_000L,
                        difficulty = it.difficulty ?: target.difficulty,
                        context = it.context ?: target.context,
                    )
                }
                draft = draft.toMutableList().also {
                    it.removeAt(splitIdx)
                    it.addAll(splitIdx, replacements)
                }
            },
        )
    }
}

/**
 * 手动新建阶段的默认难度。
 *
 * 用户明确要求「只有滑条 1-5，默认选 3」：不再有"未标注"这一档。
 * （AI 拆解仍可能给出 null —— 那是模型没标，列表里就不显示难度。）
 */
private const val DEFAULT_STEP_DIFFICULTY = 3

/** 单个阶段的编辑对话框（新建 / 长按编辑共用）。 */
@Composable
fun StepEditDialog(
    onDismiss: () -> Unit,
    onConfirm: (label: String, durationMillis: Long, difficulty: Int, context: String) -> Unit,
    /**
     * 要编辑的条目；null = 新建。
     *
     * 同一个对话框既用于"添加"也用于"长按编辑"，两边的字段必须一致 ——
     * 分别写两个对话框迟早出现"添加能填难度、编辑不能"这种不对称。
     */
    initial: StepDraft? = null,
) {
    val isEdit = initial != null
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var duration by remember { mutableLongStateOf(initial?.durationMillis ?: 60_000L) }
    // 难度**只有 1–5，默认 3**（用户明确要求）：不再有"未标注"这一档 ——
    // 原来滑条把 null 显示成 3，看着像设了、实际存 null，界面上就不显示难度。
    var difficulty by remember {
        mutableIntStateOf(initial?.difficulty ?: DEFAULT_STEP_DIFFICULTY)
    }
    var ctx by remember { mutableStateOf(initial?.context.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "编辑阶段" else "添加阶段") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("阶段名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("时长", style = MaterialTheme.typography.labelMedium)
                DurationSlider(
                    durationMillis = duration,
                    onDurationChange = { duration = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                LevelSlider(
                    label = "难度",
                    help = "越高越难，估时会留更多余量",
                    value = difficulty,
                    enabled = true,
                    onChange = { i -> difficulty = i },
                )
                OutlinedTextField(
                    value = ctx,
                    onValueChange = { ctx = it },
                    label = { Text("背景 / 理由（可空）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(label.trim(), duration, difficulty, ctx) }) {
                Text(if (isEdit) "保存" else "添加")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
