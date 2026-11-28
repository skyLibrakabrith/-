package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正计时（秒表）的轮盘进度。
 *
 * 用户反馈：「为什么正计时没轮盘动画」。
 *
 * 根因：`startStopwatch` 把 `totalMillis` 置 0（表示没有终点），而
 * `WheelTimerView` 的进度是 `remaining / total` —— 分母为 0 时直接返回 0，
 * 于是圆环**永远是空的、一动不动**。
 *
 * 现在改成按固定周期转圈：外圈 30 分钟一圈、内圈 1 分钟一圈。
 * 这个文件把「比例怎么算」抽出来钉死（`WheelTimerView` 是 Composable，测不动）。
 */
class StopwatchRingTest {

    /** 外圈一圈的时长。 */
    private val ringMillis = 30 * 60_000L

    /** 与 `WheelTimerView` 里相同的算法，抽出来便于断言。 */
    private fun outerFraction(elapsedMillis: Long): Float {
        if (elapsedMillis <= 0L) return 0f
        val f = (elapsedMillis % ringMillis).toFloat() / ringMillis
        // 正好整圈时显示满圈（否则走完 30 分钟瞬间变空，像被重置）
        return if (f == 0f) 1f else f
    }

    private fun innerFraction(elapsedMillis: Long): Float =
        (elapsedMillis % 60_000L).toFloat() / 60_000L

    @Test
    fun `刚开始时外圈接近空`() {
        assertTrue("刚开计时，外圈应接近 0", outerFraction(1_000L) < 0.01f)
    }

    @Test
    fun `走 15 分钟外圈正好半圈`() {
        assertEquals(0.5f, outerFraction(15 * 60_000L), 0.001f)
    }

    @Test
    fun `走满 30 分钟外圈显示整圈而不是归零`() {
        // 关键：不能是 0，否则用户会觉得"计时重置了"
        assertEquals(1f, outerFraction(30 * 60_000L), 0.001f)
    }

    @Test
    fun `走 45 分钟外圈重新过半`() {
        assertEquals(0.5f, outerFraction(45 * 60_000L), 0.001f)
    }

    @Test
    fun `内圈每分钟走满一圈`() {
        assertEquals(0.5f, innerFraction(30_000L), 0.001f)
        assertEquals(0f, innerFraction(60_000L), 0.001f)
        assertEquals(0.25f, innerFraction(75_000L), 0.001f)
    }

    @Test
    fun `内圈比外圈转得快`() {
        // 同一时刻，内圈走过的比例应远大于外圈（1 分钟 vs 30 分钟）
        val t = 45_000L // 45 秒
        assertTrue(
            "45 秒时内圈应接近满圈（0.75），外圈才 2.5%",
            innerFraction(t) > outerFraction(t) * 10,
        )
    }

    @Test
    fun `零值不崩且为 0`() {
        assertEquals(0f, outerFraction(0L), 0.001f)
        assertEquals(0f, innerFraction(0L), 0.001f)
    }
}
