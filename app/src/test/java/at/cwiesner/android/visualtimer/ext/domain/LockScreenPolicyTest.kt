package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁屏悬浮窗 / 锁屏通知的显示判定。
 *
 * 测试机的锁屏被关掉了（`cmd lock_settings get-disabled` 返回 true），
 * 所以真机上无法把"锁屏态"复现出来验证。判定逻辑抽成纯函数后在这里钉死，
 * 保证不会出现「亮着屏也弹悬浮窗」这种打扰用户的回归。
 */
class LockScreenPolicyTest {

    private fun show(
        master: Boolean = true,
        overlay: Boolean = true,
        locked: Boolean = true,
        running: Boolean = true,
        canOverlay: Boolean = true,
    ) = LockScreenPolicy.shouldShow(
        masterEnabled = master,
        overlayEnabled = overlay,
        keyguardLocked = locked,
        hasRunningTimer = running,
        canDrawOverlays = canOverlay,
    )

    @Test
    fun `条件全满足时显示`() {
        assertTrue(show())
    }

    @Test
    fun `总开关关掉不显示`() {
        assertFalse(show(master = false))
    }

    @Test
    fun `子开关关掉不显示`() {
        assertFalse(show(overlay = false))
    }

    @Test
    fun `解锁状态不显示（不能盖在应用上）`() {
        assertFalse("亮屏未锁屏时绝不能弹", show(locked = false))
    }

    @Test
    fun `没有计时在跑不显示`() {
        assertFalse(show(running = false))
    }

    @Test
    fun `没有悬浮窗权限不显示（降级为仅通知）`() {
        assertFalse(show(canOverlay = false))
    }

    @Test
    fun `锁屏通知与悬浮窗互相独立`() {
        // 没有悬浮窗权限时：悬浮窗不显示，但通知仍然显示剩余时间
        assertFalse(show(canOverlay = false))
        assertTrue(LockScreenPolicy.shouldExposeInNotification(true, true))
        // 总开关关掉时两者都不显示
        assertFalse(LockScreenPolicy.shouldExposeInNotification(false, true))
        assertFalse(LockScreenPolicy.shouldExposeInNotification(true, false))
    }
}
