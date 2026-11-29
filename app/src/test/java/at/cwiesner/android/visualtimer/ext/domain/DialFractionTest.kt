package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表盘填充比例（[dialOuterFraction] / [dialInnerFraction]）。
 *
 * 用户反馈：「为什么正计时没轮盘动画」。
 *
 * 根因：`startStopwatch` 把 `totalMillis` 置 0（表示没有终点），而各处表盘
 * 自己写的进度是 `remaining / total` —— 分母为 0 时直接返回 0，
 * 于是圆环**永远是空的、一动不动**。
 *
 * 现在统一走这两个函数：倒计时按剩余比例，正计时按固定周期转圈
 * （外圈 30 分钟一圈、内圈 1 分钟一圈）。
 *
 * **这个测试直接测生产函数**，不再在测试里复制一份算法 ——
 * 复制品会和实现漂移，测过了也不代表线上是对的。
 */
class DialFractionTest {

    // ---------------- 倒计时（totalMillis > 0）：剩余比例 ----------------

    @Test
    fun `倒计时按剩余比例填充`() {
        // 总 60 分钟，剩 30 分钟 → 半圈
        assertEquals(0.5f, dialOuterFraction(30 * 60_000L, 60 * 60_000L), 0.001f)
    }

    @Test
    fun `倒计时刚开始时接近满圈`() {
        assertEquals(1f, dialOuterFraction(60 * 60_000L, 60 * 60_000L), 0.001f)
    }

    @Test
    fun `倒计时到点后为空`() {
        assertEquals(0f, dialOuterFraction(0L, 60 * 60_000L), 0.001f)
    }

    @Test
    fun `倒计时比例被夹在 0 与 1 之间`() {
        // 超时后 remaining 可能为负
        assertEquals(0f, dialOuterFraction(-5_000L, 60_000L), 0.001f)
        // 数据异常时 remaining > total
        assertEquals(1f, dialOuterFraction(90_000L, 60_000L), 0.001f)
    }

    @Test
    fun `倒计时内圈按小时或分钟取模`() {
        // 总 30 分钟（< 1 小时）→ 内圈按 60 秒一格
        // 剩 30 秒 → 0.5
        assertEquals(0.5f, dialInnerFraction(30_000L, 30 * 60_000L), 0.001f)
        // 总 2 小时（>= 1 小时）→ 内圈按 1 小时一格
        // 剩 30 分钟 = 0.5 小时 → 0.5
        assertEquals(0.5f, dialInnerFraction(30 * 60_000L, 2 * 3_600_000L), 0.001f)
    }

    // ---------------- 正计时（totalMillis <= 0）：固定周期转圈 ----------------

    @Test
    fun `正计时刚开始时外圈接近空`() {
        assertTrue("刚开计时，外圈应接近 0", dialOuterFraction(1_000L, 0L) < 0.01f)
    }

    @Test
    fun `正计时走 15 分钟外圈正好半圈`() {
        assertEquals(0.5f, dialOuterFraction(15 * 60_000L, 0L), 0.001f)
    }

    @Test
    fun `正计时走满 30 分钟外圈显示整圈而不是归零`() {
        // 关键：不能是 0，否则用户会觉得"计时被重置了"
        assertEquals(1f, dialOuterFraction(30 * 60_000L, 0L), 0.001f)
    }

    @Test
    fun `正计时走 45 分钟外圈重新过半`() {
        assertEquals(0.5f, dialOuterFraction(45 * 60_000L, 0L), 0.001f)
    }

    @Test
    fun `正计时内圈每分钟走满一圈`() {
        assertEquals(0.5f, dialInnerFraction(30_000L, 0L), 0.001f)
        assertEquals(0f, dialInnerFraction(60_000L, 0L), 0.001f)
        assertEquals(0.25f, dialInnerFraction(75_000L, 0L), 0.001f)
    }

    @Test
    fun `正计时内圈比外圈转得快`() {
        // 同一时刻，内圈比例应远大于外圈（1 分钟 vs 30 分钟）
        val t = 45_000L // 45 秒
        assertTrue(
            "45 秒时内圈应接近满圈（0.75），外圈才 2.5%",
            dialInnerFraction(t, 0L) > dialOuterFraction(t, 0L) * 10,
        )
    }

    @Test
    fun `零值不崩且为 0`() {
        assertEquals(0f, dialOuterFraction(0L, 0L), 0.001f)
        assertEquals(0f, dialInnerFraction(0L, 0L), 0.001f)
        assertEquals(0f, dialOuterFraction(0L, 60_000L), 0.001f)
    }

    @Test
    fun `负的总时长按正计时处理`() {
        // totalMillis < 0 也走正计时分支，不应抛异常
        assertEquals(0.5f, dialOuterFraction(15 * 60_000L, -1L), 0.001f)
    }
}
