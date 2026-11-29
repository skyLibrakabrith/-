package at.cwiesner.android.visualtimer.ext.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 单活动估时的提示词拼装。
 *
 * 需求原话：「估时间现在不能设难度和背景」。
 *
 * 难度与背景是估时的**关键依据**（难度 4 要比难度 1 留更多余量；背景决定"做多深"），
 * 拆解路径 `splitUser` 早就带上了，单活动估时当时没跟上。
 * 这里钉住两件事：
 * 1. 用户给了就一定要出现在提示词里；
 * 2. 没给就**整行不出现** —— 不要留一个空的「背景：」让模型自己编。
 */
class EstimatePromptTest {

    @Test
    fun `只给活动时只有活动`() {
        val p = LlmPrompts.estimateUser("写周报")
        assertEquals("估算下面这件事需要多少分钟：\n写周报", p)
        assertFalse("没有难度就不该出现难度行", p.contains("难度"))
        assertFalse("没有背景就不该出现背景行", p.contains("背景"))
    }

    @Test
    fun `带难度时出现难度行`() {
        val p = LlmPrompts.estimateUser("写周报", difficulty = 4)
        assertTrue(p.contains("难度：4"))
        assertFalse(p.contains("背景"))
    }

    @Test
    fun `带背景时出现背景行`() {
        val p = LlmPrompts.estimateUser("写周报", context = "要交上去，不能糊弄")
        assertTrue(p.contains("背景/理由：要交上去，不能糊弄"))
        assertFalse(p.contains("难度"))
    }

    @Test
    fun `两者都有时都出现且顺序稳定`() {
        val p = LlmPrompts.estimateUser("写周报", difficulty = 5, context = "领导要看")
        assertTrue(p.contains("难度：5"))
        assertTrue(p.contains("背景/理由：领导要看"))
        assertTrue(p.indexOf("难度") < p.indexOf("背景"))
    }

    @Test
    fun `越界难度被夹到 1-5`() {
        assertTrue(LlmPrompts.estimateUser("x", difficulty = 99).contains("难度：5"))
        assertTrue(LlmPrompts.estimateUser("x", difficulty = 0).contains("难度：1"))
    }

    @Test
    fun `空白背景视为没给`() {
        val p = LlmPrompts.estimateUser("写周报", context = "   ")
        assertFalse("空白背景不该产生背景行", p.contains("背景"))
    }
}
