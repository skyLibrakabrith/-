package at.cwiesner.android.visualtimer.ext.ui.sequences

/**
 * 序列编辑器里对**草稿列表**的纯操作。
 *
 * 抽出来的理由：这些操作都按**下标**定位，而草稿条目是 `data class` ——
 * 内容完全相同的两条会 `equals`，用对象去找会改错行 / 删错行。
 * 这个坑在本文件的删除路径上已经踩过一次（注释还在），
 * 所以把"按下标替换"做成纯函数，用测试把边界钉住。
 *
 * 放在 `ui.sequences` 而不是 `domain`：`StepDraft` 属于界面层的草稿类型，
 * 下层不该反过来依赖它（§2.20 修过的循环依赖方向）。
 */
fun List<StepDraft>.replaceStepDraft(index: Int, value: StepDraft): List<StepDraft> {
    // 下标越界时原样返回：界面上可能出现"对话框开着时列表被别处改了"的情况，
    // 宁可什么都不做，也不抛异常或静默改别的行。
    if (index !in indices) return this
    return toMutableList().also { it[index] = value }
}
