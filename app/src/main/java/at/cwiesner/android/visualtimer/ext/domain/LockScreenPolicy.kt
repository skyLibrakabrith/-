package at.cwiesner.android.visualtimer.ext.domain

/**
 * 锁屏悬浮窗「该不该显示」的判定。
 *
 * 抽成纯函数的原因：这条判定依赖五个外部条件，其中「当前是否处于锁屏」
 * 在自动化环境里很难复现（测试机的锁屏可能是关掉的），
 * 但判定本身必须准确 —— 判错的表现是：
 * - 漏判：锁屏上看不到计时器
 * - 误判：**亮着屏、没锁屏时也弹出一个悬浮窗**，那就成了打扰
 *
 * 所以把条件和结论分开，条件由调用方去查（屏幕是否亮、是否锁屏），
 * 这里只负责"要不要显示"。
 */
object LockScreenPolicy {

    /**
     * 是否应该显示锁屏悬浮窗。
     *
     * 五个条件**全部**满足才显示：
     * 1. [masterEnabled] 设置里的「锁屏显示」总开关
     * 2. [overlayEnabled] 设置里的「锁屏悬浮窗」子开关
     * 3. [keyguardLocked] 当前处于锁屏（解锁状态下不该盖在应用上）
     * 4. [hasRunningTimer] 至少有一个计时器在跑（没有就不该有东西）
     * 5. [canDrawOverlays] 持有悬浮窗权限 —— Android 10 起
     *    **后台启动 Activity 需要它**，没有就只能靠通知
     */
    fun shouldShow(
        masterEnabled: Boolean,
        overlayEnabled: Boolean,
        keyguardLocked: Boolean,
        hasRunningTimer: Boolean,
        canDrawOverlays: Boolean,
    ): Boolean = masterEnabled && overlayEnabled && keyguardLocked && hasRunningTimer && canDrawOverlays

    /**
     * 锁屏通知里是否暴露剩余时间。
     *
     * 与悬浮窗**互相独立**：没有悬浮窗权限的用户仍然能在锁屏通知里看到剩余时间。
     */
    fun shouldExposeInNotification(
        masterEnabled: Boolean,
        notificationEnabled: Boolean,
    ): Boolean = masterEnabled && notificationEnabled
}
