package at.cwiesner.android.visualtimer.ext.domain

/**
 * AI 对话框关闭时，草稿该存成什么。
 *
 * ## 背景（用户报的问题）
 *
 * 「加计时器以后对 ai 结果不满意或者调整难度颗粒度以后不能重生成结果，
 * 只有采用和取消，那我字不是白打了」
 *
 * 这里有两个独立的坑：
 *
 * 1. **没有「重新生成」入口** —— 结果生成后按钮只剩「采用」，
 *    改了难度/颗粒度也没法用新参数再算一次（见 `AiPromptDialog` 的按钮区）。
 * 2. **取消会把草稿清掉** —— 原来的写法是
 *    「有结果就清草稿」（`if (result != null) ""`），
 *    于是"生成了结果但不满意、直接取消"时，用户打的那段字也跟着没了。
 *
 * 判据其实只有一句：**只有真正采用了结果**，草稿才算用完；
 * 其它任何关闭路径（没生成、生成后不满意、改了参数想再试）都必须保留。
 */
object AiDialogDraft {

    /**
     * @param applied 用户是否真的点了「采用」（结果已被消费）
     * @param input 输入框里当前的文字
     * @return 要写入草稿的内容；空串表示清空草稿
     */
    fun draftToPersist(applied: Boolean, input: String): String = if (applied) "" else input
}
