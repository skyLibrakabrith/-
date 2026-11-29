package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「字白打了」的回归测试。
 *
 * 用户原话：「加计时器以后对 ai 结果不满意或者调整难度颗粒度以后不能重生成结果，
 * 只有采用和取消，那我字不是白打了」。
 *
 * 这里钉住的是后半句：**只在真正采用结果时才清草稿**。
 * 曾经的实现是「只要生成过结果就清」（`if (result != null) ""`），
 * 于是"生成了但我不满意 → 取消"这一段文字会被一起清掉。
 */
class AiDialogDraftTest {

    @Test
    fun `采用了结果 → 清草稿`() {
        assertEquals("", AiDialogDraft.draftToPersist(applied = true, input = "写周报"))
    }

    @Test
    fun `生成过但没采用就取消 → 保留原文`() {
        assertEquals(
            "写周报，还带点别的",
            AiDialogDraft.draftToPersist(applied = false, input = "写周报，还带点别的"),
        )
    }

    @Test
    fun `从没生成就取消 → 保留原文`() {
        assertEquals("一堆念头", AiDialogDraft.draftToPersist(false, "一堆念头"))
    }

    @Test
    fun `改了参数想再试一把 → 仍然保留原文`() {
        // 重新生成的路径不会置 applied，所以草稿照旧保留
        assertEquals("准备面试", AiDialogDraft.draftToPersist(applied = false, input = "准备面试"))
    }

    @Test
    fun `输入为空时两种路径都存空串`() {
        assertEquals("", AiDialogDraft.draftToPersist(true, ""))
        assertEquals("", AiDialogDraft.draftToPersist(false, ""))
    }
}
