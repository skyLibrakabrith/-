package at.cwiesner.android.visualtimer.ext.domain

/**
 * 「删除前二次确认」覆盖的删除类型。
 *
 * 设置页里有一个总开关 + 每一项的独立开关：
 * 总开关管「要不要问」，单项管「这一类要不要问」。两者都开才真正弹确认框。
 */
enum class ConfirmTarget {
    /** 网格里计时器卡片右上角的垃圾桶。 */
    TimerCard,

    /** 列表视图里多选后的「删除」。 */
    TimerBatch,

    /** 面板管理 / 面板编辑器里删除整个面板。 */
    Panel,

    /** 组编辑器里删除组。 */
    Group,

    /** 删除序列（连带全部阶段）。 */
    Sequence,
    ;

    val displayName: String
        get() = when (this) {
            TimerCard -> "计时器卡片"
            TimerBatch -> "列表批量删除"
            Panel -> "面板"
            Group -> "组"
            Sequence -> "序列"
        }
}

/** 全部删除类型；设置项缺省值 = 全开。 */
val ALL_CONFIRM_TARGETS: Set<ConfirmTarget> = ConfirmTarget.entries.toSet()

/**
 * 这一次删除要不要先问一句？
 *
 * @param master 设置里的总开关（默认开）
 * @param enabled 勾选了哪些类型（默认全选）
 */
fun shouldConfirmDelete(
    master: Boolean,
    target: ConfirmTarget,
    enabled: Set<ConfirmTarget>,
): Boolean = master && target in enabled

/** 把设置值编码成字符串；空集合编码为空串（与「键不存在=全开」区分开）。 */
fun encodeConfirmTargets(targets: Set<ConfirmTarget>): String =
    ConfirmTarget.entries.filter { it in targets }.joinToString(",") { it.name }

/**
 * 解析设置值。
 *
 * 键不存在 → 全部开启（新装用户的默认）；
 * 存在但为空串 → 一个都不问（用户主动全关）；
 * 非法名字忽略，避免旧版本残留导致解析失败。
 */
fun decodeConfirmTargets(raw: String?): Set<ConfirmTarget> {
    if (raw == null) return ALL_CONFIRM_TARGETS
    if (raw.isBlank()) return emptySet()
    val names = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    return ConfirmTarget.entries.filter { it.name in names }.toSet()
}
