package at.cwiesner.android.visualtimer.ext.ui.sequences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 序列草稿「按下标替换」的边界。
 *
 * 为什么值得一测：草稿条目是 `data class`，**两条内容相同的会 `equals`**。
 * 序列编辑器里的删除/拆解路径都因为"拿对象去找行"而改错过行（代码里留着注释），
 * 所以长按编辑统一改成按下标替换，这里把边界钉死：
 * - 只换目标那一格，顺序与长度不变
 * - 下标越界原样返回（不抛异常、不改别的行）
 */
class StepDraftOpsTest {

    private fun step(label: String, minutes: Long = 5, difficulty: Int? = 3) =
        StepDraft(label = label, durationMillis = minutes * 60_000L, difficulty = difficulty)

    @Test
    fun `替换中间一条时其余位置不变`() {
        val draft = listOf(step("查数据"), step("写初稿"), step("校对"))
        val result = draft.replaceStepDraft(1, step("写正文", minutes = 30))
        assertEquals(3, result.size)
        assertEquals(listOf("查数据", "写正文", "校对"), result.map { it.label })
        assertEquals(30 * 60_000L, result[1].durationMillis)
    }

    @Test
    fun `内容完全相同的两条只改目标那一格`() {
        // 两条 label 一模一样：用对象去找会改错行，按下标就不会
        val draft = listOf(step("写初稿"), step("写初稿"))
        val result = draft.replaceStepDraft(1, step("写初稿", minutes = 45))
        assertEquals(5 * 60_000L, result[0].durationMillis)
        assertEquals(45 * 60_000L, result[1].durationMillis)
    }

    @Test
    fun `首尾两条也能改`() {
        val draft = listOf(step("A"), step("B"), step("C"))
        assertEquals("X", draft.replaceStepDraft(0, step("X"))[0].label)
        assertEquals("Y", draft.replaceStepDraft(2, step("Y"))[2].label)
    }

    @Test
    fun `下标越界原样返回`() {
        val draft = listOf(step("A"))
        assertSame("负下标不改", draft, draft.replaceStepDraft(-1, step("X")))
        assertSame("超长下标不改", draft, draft.replaceStepDraft(1, step("X")))
        assertSame("空列表不改", emptyList<StepDraft>(), emptyList<StepDraft>().replaceStepDraft(0, step("X")))
    }

    @Test
    fun `难度与背景一起被替换`() {
        val draft = listOf(step("A", difficulty = null))
        val result = draft.replaceStepDraft(0, step("A", difficulty = 5).copy(context = "要交上去"))
        assertEquals(5, result[0].difficulty)
        assertEquals("要交上去", result[0].context)
    }
}
