package at.cwiesner.android.visualtimer.ext.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 序列悬浮窗圆盘的显示规则。
 *
 * 用户需求原文：
 * - 「只需要把那个数字倒计时改成轮盘」→ 序列名 / 圆盘 / 阶段名三条仍然保留
 * - 「超时以后轮盘也要动」+「计时时间到以后所有正计时圆弧走一圈改成十五分钟」
 *
 * 所以这里钉住三件事：
 * 1. 倒计时态：中央是剩余时间、扇形按剩余比例、不转圈
 * 2. 走完等确认：扇形画满（不是清零）、中央正计时、转圈位置 = 已经过去多久 / 15 分钟
 * 3. 暂停要在标题里写出来
 */
class SequenceOverlayDisplayTest {

    private fun running(
        remaining: Long = 60_000L,
        total: Long = 5 * 60_000L,
        paused: Boolean = false,
    ) = SequenceOverlayDisplayMap.of(
        sequenceName = "准备面试",
        stepCaption = "第 2 阶段 · 收集资料",
        countdownText = "1m00s",
        awaitingConfirm = false,
        paused = paused,
        overdue = false,
        remainingMillis = remaining,
        totalMillis = total,
        elapsedMillis = 0L,
        overtimeMillis = 0L,
    )

    private fun confirming(
        elapsed: Long = 30_000L,
        overtime: Long = 0L,
        overdue: Boolean = false,
    ) = SequenceOverlayDisplayMap.of(
        sequenceName = "准备面试",
        stepCaption = "收集资料 · 下一步：写作",
        countdownText = "",
        awaitingConfirm = true,
        paused = false,
        overdue = overdue,
        remainingMillis = 0L,
        totalMillis = 5 * 60_000L,
        elapsedMillis = elapsed,
        overtimeMillis = overtime,
    )

    // ---------------- 倒计时态 ----------------

    @Test
    fun `倒计时态中央是剩余时间 扇形按比例 不转圈`() {
        val d = running(remaining = 60_000L, total = 5 * 60_000L)
        assertEquals("1m00s", d.label)
        assertEquals(0.2f, d.progress, 0.001f)
        assertFalse("倒计时阶段不转圈，数字本身在动", d.spinning)
        assertEquals("准备面试", d.title)
        assertEquals("第 2 阶段 · 收集资料", d.stepText)
    }

    @Test
    fun `暂停时要写进标题`() {
        // 数字冻住时不能让人以为卡死了
        assertEquals("准备面试 · 已暂停", running(paused = true).title)
    }

    // ---------------- 走完等确认（超时时圆盘要动） ----------------

    @Test
    fun `等确认时扇形画满而不是清零`() {
        val d = confirming()
        assertEquals(1f, d.progress, 0.001f)
        assertTrue("走完以后圆盘要转圈", d.spinning)
    }

    @Test
    fun `等确认时中央显示正计时`() {
        assertEquals("+00:30", confirming(elapsed = 30_000L).label)
        assertEquals("+01:05", confirming(elapsed = 65_000L).label)
        assertEquals("+1:00:00", confirming(elapsed = 3_600_000L).label)
    }

    @Test
    fun `超时后转圈位置按超时时长算`() {
        // 超时 5 分钟 = 15 分钟一圈的 1/3
        assertEquals(1f / 3f, confirming(overtime = 5 * 60_000L, overdue = true).spinFraction, 0.001f)
        // 超时 7.5 分钟 = 半圈
        assertEquals(0.5f, confirming(overtime = 450_000L, overdue = true).spinFraction, 0.001f)
    }

    @Test
    fun `没超时但已在等确认时按正计时时长转圈`() {
        // 没设超时的序列：走完之后一直正计时，弧也要动，否则看着像卡住
        assertEquals(0.5f, confirming(elapsed = 450_000L).spinFraction, 0.001f)
    }

    @Test
    fun `一圈正好十五分钟 超过再绕一圈`() {
        assertEquals(0f, OverlayDialView.spinFractionFor(0L), 0.0001f)
        assertEquals(0.5f, OverlayDialView.spinFractionFor(450_000L), 0.001f)
        // 整 15 分钟应该回到起点（取模），而不是停在 1
        assertEquals(0f, OverlayDialView.spinFractionFor(900_000L), 0.0001f)
        // 16 分钟 = 1 分钟 / 15 分钟
        assertEquals(1f / 15f, OverlayDialView.spinFractionFor(960_000L), 0.001f)
        assertEquals("负值按 0 处理（时钟回拨等）", 0f, OverlayDialView.spinFractionFor(-5L), 0.0001f)
    }

    // ---------------- 格式化 ----------------

    @Test
    fun `正计时读数的格式`() {
        assertEquals("00:00", SequenceOverlayDisplayMap.formatMmSs(0L))
        assertEquals("00:59", SequenceOverlayDisplayMap.formatMmSs(59_000L))
        assertEquals("01:00", SequenceOverlayDisplayMap.formatMmSs(60_000L))
        assertEquals("59:59", SequenceOverlayDisplayMap.formatMmSs(3_599_000L))
        assertEquals("1:00:00", SequenceOverlayDisplayMap.formatMmSs(3_600_000L))
        assertEquals("负数不会显示成负时间", "00:00", SequenceOverlayDisplayMap.formatMmSs(-1_000L))
    }
}
