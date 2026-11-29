package at.cwiesner.android.visualtimer.ext.domain

import at.cwiesner.android.visualtimer.ext.ui.wheel.thresholdBucketOf
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 阈值模式的「落到第几档」判定。
 *
 * ## 为什么要单独抽这个纯函数
 *
 * 原来这段逻辑在 `colorForRemaining(remainingMillis, running, ...)` 里，开头是：
 *
 * ```kotlin
 * if (!running) return ExtColors.Primary
 * ```
 *
 * 于是**阈值模式下一按暂停，盘面立刻从橙色跳回主色**，看起来像被重置了。
 * 而 Interval / Fraction 两种模式没有这个分支 ——
 * 「暂停不变色」这个承诺只对两种模式成立（架构评审 §2.11）。
 *
 * 现在档位计算 `thresholdBucketOf` **根本不接收 `running`**，
 * 结构上就不可能因为暂停而改变档位。
 *
 * 另外这个函数只返回 `Int`，不碰 Compose 的 `Color` ——
 * 本机 `run_tests.py` 的跑架不带 compose-ui-graphics，返回 `Color` 的函数测不了。
 */
class ThresholdBucketTest {

    /** 阈值列表按「剩余分钟数」降序：剩余 <= 10 分钟用第 0 档，<= 5 分钟用第 1 档。 */
    private val thresholds = listOf(10L, 5L)

    @Test
    fun `剩余落进第一档`() {
        assertEquals(0, thresholdBucketOf(6 * 60_000L, thresholds))
    }

    @Test
    fun `剩余落进第二档`() {
        assertEquals(1, thresholdBucketOf(3 * 60_000L, thresholds))
    }

    @Test
    fun `剩余大于所有阈值时回到第一档`() {
        // 50 分钟 > 两个阈值 → 用最宽松的一档（0）
        assertEquals(0, thresholdBucketOf(50 * 60_000L, thresholds))
    }

    @Test
    fun `正好等于阈值时算进该档`() {
        assertEquals(0, thresholdBucketOf(10 * 60_000L, thresholds))
        assertEquals(1, thresholdBucketOf(5 * 60_000L, thresholds))
    }

    @Test
    fun `剩余为零时落进最后一档`() {
        assertEquals(1, thresholdBucketOf(0L, thresholds))
    }

    @Test
    fun `阈值未配置时返回第一档`() {
        assertEquals(0, thresholdBucketOf(5 * 60_000L, emptyList()))
    }

    @Test
    fun `单档阈值`() {
        val single = listOf(15L)
        assertEquals(0, thresholdBucketOf(10 * 60_000L, single))
        assertEquals(0, thresholdBucketOf(20 * 60_000L, single))
    }

    @Test
    fun `三档阈值逐档命中`() {
        val three = listOf(30L, 15L, 5L)
        assertEquals(0, thresholdBucketOf(20 * 60_000L, three))
        assertEquals(1, thresholdBucketOf(10 * 60_000L, three))
        assertEquals(2, thresholdBucketOf(2 * 60_000L, three))
    }

    @Test
    fun `不足一分钟按 0 分钟算`() {
        // 30 秒 → mins = 0，落进最后一档
        assertEquals(1, thresholdBucketOf(30_000L, thresholds))
    }
}
