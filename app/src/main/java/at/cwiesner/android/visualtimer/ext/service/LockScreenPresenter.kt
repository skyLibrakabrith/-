package at.cwiesner.android.visualtimer.ext.service

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.util.Log
import at.cwiesner.android.visualtimer.ext.ExtApplication
import at.cwiesner.android.visualtimer.ext.domain.LockScreenPolicy
import at.cwiesner.android.visualtimer.ext.ui.LockOverlayActivity
import at.cwiesner.android.visualtimer.ext.util.logCatching
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 决定「锁屏悬浮窗」什么时候出现。
 *
 * ## 触发条件（四条全满足）
 *
 * 1. 屏幕是亮的（收到 `ACTION_SCREEN_ON`；灭屏时不用画）
 * 2. 处于锁屏（`KeyguardManager.isKeyguardLocked`）
 * 3. 至少有一个计时器在跑
 * 4. 设置里「锁屏显示」+「锁屏悬浮窗」都开着
 *
 * 另外需要**悬浮窗权限**：Android 10 起后台启动 Activity 受限，只有持有
 * `SYSTEM_ALERT_WINDOW` 的应用才被允许。没有权限时不强行拉起，降级为只有锁屏通知
 * （设置页已经写明这一点，不静默失败）。
 *
 * ## 为什么不在 Service 里画
 *
 * 悬浮窗（`TYPE_APPLICATION_OVERLAY`）不会显示在锁屏之上，这是系统限制；
 * 锁屏上能画东西的只有 `showWhenLocked` 的 Activity。所以这里只负责"拉起/收起"，
 * 真正的绘制在 [LockOverlayActivity]。
 */
object LockScreenPresenter {

    private const val TAG = "LockScreen"

    private var attached = false
    private lateinit var app: ExtApplication

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> sync()
                Intent.ACTION_USER_PRESENT -> {
                    // 解锁：If 有悬浮窗就让它自己 finish（它也会自查 keyguard）
                    sync()
                }
                Intent.ACTION_SCREEN_OFF -> sync()
            }
        }
    }

    /** 由 [ExtApplication.onCreate] 调用一次。 */
    fun attach(application: ExtApplication) {
        if (attached) return
        attached = true
        app = application

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        // ACTION_SCREEN_ON/OFF 不能在 manifest 里静态注册，只能动态注册。
        logCatching("lock-receiver") { application.registerReceiver(receiver, filter) }

        // 计时开始/结束、设置变化都要重新判断一次
        application.appScope.launch {
            combine(
                application.panelRunner.runtimes,
                application.settings.lockScreenEnabled,
                application.settings.lockScreenOverlay,
            ) { runtimes, enabled, overlay ->
                Triple(runtimes.values.any { it.running }, enabled, overlay)
            }.distinctUntilChanged().collect { sync() }
        }
    }

    /** 重新判断：该显示就拉起，不该显示就让它自己收（Activity 每秒自查）。 */
    private fun sync() {
        if (!attached) return
        app.appScope.launch { syncSuspended() }
    }

    private suspend fun syncSuspended() {
        if (LockOverlayActivity.Showing) return

        val result = LockScreenPolicy.shouldShow(
            masterEnabled = runCatching { app.settings.lockScreenEnabled.first() }.getOrDefault(true),
            overlayEnabled = runCatching { app.settings.lockScreenOverlay.first() }.getOrDefault(true),
            keyguardLocked = (app.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)
                ?.isKeyguardLocked == true,
            hasRunningTimer = app.panelRunner.runtimes.value.values.any { it.running },
            // Android 10+ 后台启动 Activity 需要悬浮窗权限；没有就只保留锁屏通知
            canDrawOverlays = runCatching { Settings.canDrawOverlays(app) }.getOrDefault(false),
        )
        if (!result) {
            if (!runCatching { Settings.canDrawOverlays(app) }.getOrDefault(false)) {
                Log.i(TAG, "跳过锁屏悬浮窗：没有悬浮窗权限（仅保留锁屏通知）")
            }
            return
        }

        logCatching("lock-start") {
            app.startActivity(LockOverlayActivity.intent(app))
            LockOverlayActivity.Showing = true
        }
    }
}
