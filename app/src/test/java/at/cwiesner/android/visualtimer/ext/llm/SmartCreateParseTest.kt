package at.cwiesner.android.visualtimer.ext.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「AI 懒人版加计时器」的判定结果解析。
 *
 * 这一步决定用户点「加计时器」之后是**建一个计时器**还是**建一条序列**，
 * 判错就会让用户拿到完全不对的东西，所以三种模型行为都要能接住：
 * 1. 正确给了 `kind`
 * 2. 没给 `kind`，但给了 `groups` → 序列
 * 3. 没给 `kind`，但给了 `label` + 分钟数 → 单个计时器
 */
class SmartCreateParseTest {

    @Test
    fun `单个计时器`() {
        val plan = AiJson.parseSmartCreate("""{"kind":"timer","label":"写周报","minutes":45}""")
        assertTrue(plan is SmartCreatePlan.SingleTimer)
        plan as SmartCreatePlan.SingleTimer
        assertEquals("写周报", plan.label)
        assertEquals(45, plan.minutes)
    }

    @Test
    fun `序列`() {
        val json = """
            {"kind":"sequence","groups":[
              {"name":"准备","items":[{"title":"查资料","minutes":20}]},
              {"name":"写作","items":[{"title":"写初稿","minutes":40}]}
            ]}
        """.trimIndent()
        val plan = AiJson.parseSmartCreate(json)
        assertTrue(plan is SmartCreatePlan.Sequence)
        plan as SmartCreatePlan.Sequence
        assertEquals(2, plan.groups.size)
        assertEquals("准备", plan.groups[0].name)
        assertEquals(20, plan.groups[0].items[0].minutes)
    }

    @Test
    fun `没给 kind 但带 groups 时按序列处理`() {
        val json = """{"groups":[{"name":"A","items":[{"title":"a1","minutes":10}]}]}"""
        val plan = AiJson.parseSmartCreate(json)
        assertTrue("缺 kind 时应按内容判断为序列", plan is SmartCreatePlan.Sequence)
    }

    @Test
    fun `没给 kind 但带 label 与分钟数时按单个计时器处理`() {
        val plan = AiJson.parseSmartCreate("""{"label":"写周报","minutes":30}""")
        assertTrue(plan is SmartCreatePlan.SingleTimer)
    }

    @Test
    fun `单个计时器缺分钟数判失败（不编默认时长）`() {
        // 宁可让用户重试，也不能凭空给一个时长
        assertNull(AiJson.parseSmartCreate("""{"kind":"timer","label":"写周报"}"""))
    }

    @Test
    fun `单个计时器缺标签判失败`() {
        assertNull(AiJson.parseSmartCreate("""{"kind":"timer","minutes":30}"""))
    }

    @Test
    fun `坏 JSON 返回 null`() {
        assertNull(AiJson.parseSmartCreate("这不是 JSON"))
        assertNull(AiJson.parseSmartCreate(""))
    }

    @Test
    fun `markdown 围栏里的 JSON 也能解析`() {
        val raw = "```json\n{\"kind\":\"timer\",\"label\":\"看书\",\"minutes\":25}\n```"
        val plan = AiJson.parseSmartCreate(raw)
        assertTrue(plan is SmartCreatePlan.SingleTimer)
    }

    @Test
    fun `kind 明确为 timer 时忽略同时给出的 groups`() {
        val json = """{"kind":"timer","label":"写周报","minutes":20,
            "groups":[{"name":"A","items":[{"title":"a1","minutes":10}]}]}"""
        val plan = AiJson.parseSmartCreate(json)
        assertTrue("应以 kind 为准", plan is SmartCreatePlan.SingleTimer)
    }
}
