package at.cwiesner.android.visualtimer.ext.ui.sequences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 序列编辑器「未保存修改」草稿的编解码。
 *
 * 用户报的问题：「编辑序列时如果不保存，切到其他页面进度就会直接丢失」。
 * 草稿存 DataStore，格式必须是**能忠实还原**的 —— 26 个阶段的顺序、难度、背景
 * 丢一个都等于白存。这里钉住往返一致性，以及坏数据不许把编辑器挡住。
 */
class SequenceDraftCodecTest {

    private fun step(
        label: String,
        minutes: Long = 5,
        difficulty: Int? = 3,
        context: String? = null,
    ) = StepDraft(
        label = label,
        durationMillis = minutes * 60_000L,
        difficulty = difficulty,
        context = context,
    )

    @Test
    fun `往返后名称与超时设置不变`() {
        val snap = SequenceDraftCodec.snapshotOf(
            name = "准备面试",
            timeoutMillis = 90_000L,
            timeoutEnabled = true,
            steps = listOf(step("查公司")),
        )
        val back = SequenceDraftCodec.decode(SequenceDraftCodec.encode(snap))
        assertEquals("准备面试", back?.name)
        assertEquals(90_000L, back?.timeoutMillis)
        assertEquals(true, back?.timeoutEnabled)
    }

    @Test
    fun `阶段顺序与字段完整还原`() {
        val steps = listOf(
            step("A", minutes = 1, difficulty = 1, context = "先摸底"),
            step("B", minutes = 25, difficulty = 5, context = null),
            step("C", minutes = 3, difficulty = null),
        )
        val snap = SequenceDraftCodec.snapshotOf("x", 0L, false, steps)
        val back = SequenceDraftCodec.stepsOf(SequenceDraftCodec.decode(SequenceDraftCodec.encode(snap))!!)
        assertEquals(listOf("A", "B", "C"), back.map { it.label })
        assertEquals(listOf(60_000L, 25 * 60_000L, 3 * 60_000L), back.map { it.durationMillis })
        assertEquals(listOf(1, 5, null), back.map { it.difficulty })
        assertEquals(listOf("先摸底", null, null), back.map { it.context })
    }

    @Test
    fun `自由文本里的特殊字符不会被拆坏`() {
        // 用 JSON 而不是分隔符拼串，就是为了这种输入
        val weird = "a|b\nc\"d\\e · f"
        val snap = SequenceDraftCodec.snapshotOf("名|字\n串", 0L, false, listOf(step(weird, context = weird)))
        val back = SequenceDraftCodec.decode(SequenceDraftCodec.encode(snap))!!
        assertEquals("名|字\n串", back.name)
        assertEquals(weird, SequenceDraftCodec.stepsOf(back)[0].label)
        assertEquals(weird, SequenceDraftCodec.stepsOf(back)[0].context)
    }

    @Test
    fun `空阶段列表也能往返`() {
        val snap = SequenceDraftCodec.snapshotOf("空", 0L, false, emptyList())
        val back = SequenceDraftCodec.decode(SequenceDraftCodec.encode(snap))
        assertEquals(0, back?.steps?.size)
    }

    @Test
    fun `没有草稿或坏数据都返回 null`() {
        assertNull(SequenceDraftCodec.decode(null))
        assertNull(SequenceDraftCodec.decode(""))
        assertNull(SequenceDraftCodec.decode("   "))
        assertNull("不是 JSON", SequenceDraftCodec.decode("这不是 JSON"))
        assertNull("JSON 但字段不对", SequenceDraftCodec.decode("""{"foo":1}"""))
    }

    @Test
    fun `草稿键按序列隔离`() {
        assertEquals("seqedit:7", SequenceDraftCodec.keyOf(7L))
        assert(SequenceDraftCodec.keyOf(7L) != SequenceDraftCodec.keyOf(8L))
    }
}
