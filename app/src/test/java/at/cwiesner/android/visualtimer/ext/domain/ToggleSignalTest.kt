package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 底部导航「已在当前页时再点一次」这个自增信号的消费判据。
 *
 * ## 钉住的历史 bug
 *
 * 警报页曾经写成 `if (toggleModeSignal > 0) { 切换振动/铃声 }`。
 * tick 由导航层 `remember` 持有，**只要用户切过一次就永远 > 0** ——
 * 于是每次从别的标签切回警报页、页面重建、`LaunchedEffect` 首次执行，
 * 都会再切一次。用户报的现象是「从其他面板切换到铃声面板的时候会切换视图，
 * 切一次换一次」。
 *
 * 面板页修过同一个坑（用 `lastHandledToggle` 记住处理到哪一次），警报页当时没跟上。
 * 现在两边共用 [shouldHandleToggle]，这条测试保证判据不再退化。
 */
class ToggleSignalTest {

    @Test
    fun `首次进入不触发（信号与已处理值相同）`() {
        // 页面刚组合：lastHandled 初值取当前信号 → 不切换
        assertFalse(shouldHandleToggle(signal = 0, lastHandled = 0))
        assertFalse("用户以前切过一次（signal=3），重建后也不该再切", shouldHandleToggle(3, 3))
    }

    @Test
    fun `点了第二次才触发`() {
        assertTrue(shouldHandleToggle(signal = 1, lastHandled = 0))
        assertTrue(shouldHandleToggle(signal = 4, lastHandled = 3))
    }

    @Test
    fun `处理过后不重复触发`() {
        var lastHandled = 0
        assertTrue(shouldHandleToggle(1, lastHandled))
        lastHandled = 1
        assertFalse("同一次信号只能切一次", shouldHandleToggle(1, lastHandled))
        assertFalse(shouldHandleToggle(1, lastHandled))
    }

    @Test
    fun `连点两次各切一次`() {
        var lastHandled = 0
        assertTrue(shouldHandleToggle(1, lastHandled)); lastHandled = 1
        assertTrue("第二次点击也要能触发（Boolean 会被去重，所以用自增）", shouldHandleToggle(2, lastHandled)); lastHandled = 2
        assertFalse(shouldHandleToggle(2, lastHandled))
    }
}
