package at.cwiesner.android.visualtimer.ext.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import at.cwiesner.android.visualtimer.ext.ExtApplication
import at.cwiesner.android.visualtimer.ext.domain.DeadlineCalculator
import at.cwiesner.android.visualtimer.ext.domain.TimerRuntime
import at.cwiesner.android.visualtimer.ext.domain.dialOuterFraction
import at.cwiesner.android.visualtimer.ext.service.OverlayDialView
import kotlinx.coroutines.launch

/**
 * 锁屏悬浮窗（锁屏状态下显示正在跑的计时器圆盘）。
 *
 * ## 为什么是 Activity 而不是 WindowManager 悬浮窗
 *
 * `TYPE_APPLICATION_OVERLAY` 的窗口**不会**显示在锁屏（keyguard）之上 ——
 * 这是系统的硬限制。要在锁屏上画东西，唯一不需要额外权限的做法是一个
 * `setShowWhenLocked(true)` 的 Activity。所以这里用一个**透明、无标题、不点亮屏幕**
 * 的 Activity 冒充悬浮窗：
 *
 * - `showWhenLocked`：锁屏时也能显示
 * - 透明主题 + 顶部对齐小窗：看起来像悬浮卡片，不遮挡锁屏壁纸
 * - **不** `turnScreenOn`：不会自己点亮屏幕（省电，也不打扰）
 *
 * ## 谁来决定显示/隐藏
 *
 * 由 [at.cwiesner.android.visualtimer.ext.service.LockScreenPresenter] 在
 * 「屏幕亮 + 处于锁屏 + 有计时在跑 + 设置开启」时拉起本页；
 * 本页自己负责在「解锁 / 没有计时在跑了」时 `finish()`。
 *
 * 画盘复用 [OverlayDialView]（与计时器悬浮窗同一套视觉），不另画一套。
 */
class LockOverlayActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val app get() = application as ExtApplication

    private lateinit var dialRow: LinearLayout
    private lateinit var title: TextView
    private val dials = mutableMapOf<Long, OverlayDialView>()

    private val tick = object : Runnable {
        override fun run() {
            if (!render()) return
            handler.postDelayed(this, TICK_MILLIS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 锁屏上显示；但不主动点亮屏幕（turnScreenOn = false 是默认值，不设置）
        setShowWhenLocked(true)

        window?.let { w ->
            w.setBackgroundDrawableResource(android.R.color.transparent)
            w.setDimAmount(0f)
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            // 卡在屏幕上部，别挡住锁屏时钟
            setPadding(dp(16), dp(96), dp(16), 0)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
        }
        dialRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        column.addView(title)
        column.addView(
            dialRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ),
        )
        // 点一下进应用（与通知的行为一致：只是"回去处理"，不是"停止"）
        root.setOnClickListener { openApp() }
        setContentView(root)

        // 关掉锁屏悬浮窗设置时立即收起
        app.appScope.launch {
            app.settings.lockScreenOverlay.collect { on ->
                if (!on) finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!render()) return
        handler.postDelayed(tick, TICK_MILLIS)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    /**
     * 刷新画面；返回 false 表示"该结束了"（已解锁 / 没有计时在跑）。
     */
    private fun render(): Boolean {
        // 解锁了就收起来 —— 用户回到应用自己能看见计时器
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard?.isKeyguardLocked != true) {
            finish()
            return false
        }
        val running = app.panelRunner.runtimes.value.values
            .filter { it.running }
            .take(MAX_DIALS)
        if (running.isEmpty()) {
            finish()
            return false
        }
        title.text = if (running.size == 1) "计时中" else "${running.size} 个计时中"

        // 增删圆盘：按 timerId 复用已有的 view，避免每秒重建导致闪烁
        val wanted = running.map { it.timerId }.toSet()
        dials.keys.filter { it !in wanted }.forEach { id ->
            dials.remove(id)?.let { dialRow.removeView(it) }
        }
        running.forEach { rt ->
            val view = dials.getOrPut(rt.timerId) {
                OverlayDialView(this).also { v ->
                    dialRow.addView(
                        v,
                        LinearLayout.LayoutParams(dp(96), dp(96)).apply {
                            marginEnd = dp(10)
                        },
                    )
                }
            }
            bind(view, rt)
        }
        return true
    }

    private fun bind(v: OverlayDialView, rt: TimerRuntime) {
        val remaining = rt.remainingMillis.coerceAtLeast(0L)
        v.label = rt.label ?: "计时"
        v.caption = DeadlineCalculator.formatRemaining(remaining)
        v.progress = dialOuterFraction(remaining, rt.totalMillis)
        v.overdue = rt.isOverdue
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { startActivity(i) }
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        Showing = false
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val TICK_MILLIS = 1000L
        private const val MAX_DIALS = 3

        /** 是否已经有一个锁屏悬浮窗在显示（避免重复拉起）。 */
        @Volatile
        var Showing: Boolean = false
            internal set

        /** 供 [at.cwiesner.android.visualtimer.ext.service.LockScreenPresenter] 判断要不要拉起。 */
        fun intent(context: Context): Intent =
            Intent(context, LockOverlayActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
