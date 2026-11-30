package at.cwiesner.android.visualtimer.ext.domain

import at.cwiesner.android.visualtimer.ext.data.Step
import at.cwiesner.android.visualtimer.ext.data.TimerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「一个跑完的阶段 → 一条归档行」的换算。
 *
 * 这是用户报的第二个问题的核心：「26 个阶段的长序列，做完前几个阶段后把它们删掉
 * 接着做后面的，归档不会自动保存」。现在每结算一步就写一条，
 * 这里把写入内容的每一步换算都钉住：
 * - 标签必须带「序列名 · 阶段名」（归档表没有归属列）
 * - 区间 = 结算时刻往前推实际用时
 * - `completed` = 实际 >= 计划
 * - 太短的阶段不写（避免跳步刷出 0 秒记录）
 */
class SequenceStepArchiveTest {

    private fun run(
        index: Int = 0,
        label: String? = "写初稿",
        plannedMillis: Long = 5 * 60_000L,
        actualMillis: Long = 5 * 60_000L,
    ) = StepRun(
        stepIndex = index,
        step = Step(
            id = (index + 1).toLong(),
            sequenceId = 1L,
            durationMillis = plannedMillis,
            label = label,
            order = index,
        ),
        actualMillis = actualMillis,
    )

    @Test
    fun `标签带「序列名 · 阶段名」前缀`() {
        val row = SequenceStepArchive.build(run(label = "写初稿"), "准备面试", nowMillis = 1_000_000L)
        assertNotNull(row)
        assertEquals("准备面试 · 写初稿", row!!.label)
    }

    @Test
    fun `阶段没起名时用第 N 阶段`() {
        val row = SequenceStepArchive.build(run(index = 2, label = null), "S", 1_000_000L)
        assertEquals("S · 第3阶段", row!!.label)
    }

    @Test
    fun `区间是结算时刻往前推实际用时`() {
        val now = 10_000_000L
        val row = SequenceStepArchive.build(
            run(plannedMillis = 5 * 60_000L, actualMillis = 3 * 60_000L),
            "S",
            nowMillis = now,
        )!!
        assertEquals(now, row.endedAt)
        assertEquals(now - 3 * 60_000L, row.startedAt)
        assertEquals(5 * 60_000L, row.plannedMillis)
        assertEquals(TimerKind.Countdown.name, row.kind)
    }

    @Test
    fun `completed 判据是实际大于等于计划`() {
        val planned = 5 * 60_000L
        assertTrue(SequenceStepArchive.build(run(actualMillis = planned), "S", 9_000_000L)!!.completed)
        assertTrue(
            "超时也算按时完成（与计时器侧语义一致）",
            SequenceStepArchive.build(run(actualMillis = planned + 60_000L), "S", 9_000_000L)!!.completed,
        )
        assertEquals(
            false,
            SequenceStepArchive.build(run(actualMillis = planned - 60_000L), "S", 9_000_000L)!!.completed,
        )
    }

    @Test
    fun `太短的阶段不写归档`() {
        // 跳步会立刻结算一个几乎 0 秒的阶段，不该在归档里刷出一堆空记录
        assertNull(SequenceStepArchive.build(run(actualMillis = 0L), "S", 9_000_000L))
    }

    @Test
    fun `时刻很早时 startedAt 不会变成负数`() {
        val row = SequenceStepArchive.build(run(actualMillis = 60_000L), "S", nowMillis = 1_000L)!!
        assertEquals(0L, row.startedAt)
        assertEquals(1_000L, row.endedAt)
    }
}
