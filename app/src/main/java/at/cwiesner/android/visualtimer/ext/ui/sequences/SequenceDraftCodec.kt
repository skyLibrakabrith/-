package at.cwiesner.android.visualtimer.ext.ui.sequences

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 序列编辑器「未保存的修改」快照。
 *
 * ## 为什么需要它
 *
 * 用户报的问题：「编辑序列时如果不保存，切到其他页面进度就会直接丢失，没有自动保存功能」。
 *
 * 序列编辑器是整屏编辑（不是弹窗），切到别的标签时组合被销毁，
 * `remember` 里的名称 / 超时 / 阶段草稿全部丢失 —— 26 个阶段的序列重排一次很痛。
 *
 * 这里存的是**草稿**（DataStore），不是直接写库：用户仍要点「保存」才算改完，
 * 「取消」= 丢弃。重新打开编辑器时如果发现草稿，弹窗问「恢复 / 丢弃」。
 *
 * ## 为什么不用 `rememberSaveable`
 *
 * `rememberSaveable` 只能跨**配置变更/进程重建**，跨标签切换也不一定保住
 * （`SaveableStateHolder` 里存的是 saveable 状态，但编辑器是同一 Activity 的
 * 子组合，且阶段数量大、Safer 序列化要求实现 Saver）。
 * 存到 DataStore 更直接：不依赖组合生命周期。
 */
@Serializable
internal data class SequenceDraftSnapshot(
    val name: String,
    val timeoutMillis: Long,
    val timeoutEnabled: Boolean,
    val steps: List<DraftStep>,
) {
    @Serializable
    internal data class DraftStep(
        val label: String,
        val durationMillis: Long,
        val difficulty: Int? = null,
        val context: String? = null,
    )
}

/**
 * 草稿的序列化。
 *
 * 用 JSON 而不是自定义分隔符：阶段名/背景是自由文本，用户完全可能输入任何字符，
 * 用分隔符拼串迟早被某个 `|` 或换行拆坏。
 */
internal object SequenceDraftCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 草稿在 DataStore 里的键：按序列 id 隔离（不同序列互不覆盖）。 */
    fun keyOf(sequenceId: Long): String = "seqedit:$sequenceId"

    fun encode(snapshot: SequenceDraftSnapshot): String = json.encodeToString(snapshot)

    /** 解析失败一律返回 null（宁可当作"没有草稿"，也不要让坏数据挡住编辑器）。 */
    fun decode(raw: String?): SequenceDraftSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<SequenceDraftSnapshot>(raw) }.getOrNull()
    }

    /** 从编辑器当前状态构造快照。 */
    fun snapshotOf(
        name: String,
        timeoutMillis: Long,
        timeoutEnabled: Boolean,
        steps: List<StepDraft>,
    ): SequenceDraftSnapshot = SequenceDraftSnapshot(
        name = name,
        timeoutMillis = timeoutMillis,
        timeoutEnabled = timeoutEnabled,
        steps = steps.map {
            SequenceDraftSnapshot.DraftStep(
                label = it.label,
                durationMillis = it.durationMillis,
                difficulty = it.difficulty,
                context = it.context,
            )
        },
    )

    /** 把快照还原成编辑器草稿列表。 */
    fun stepsOf(snapshot: SequenceDraftSnapshot): List<StepDraft> = snapshot.steps.map {
        StepDraft(
            label = it.label,
            durationMillis = it.durationMillis,
            difficulty = it.difficulty,
            context = it.context,
        )
    }
}
