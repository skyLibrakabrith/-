package at.cwiesner.android.visualtimer.ext.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * 四个前台服务共用的通知样板。
 *
 * ## 为什么需要
 *
 * `TimerOverlayService` / `SequenceOverlayService` / `AlertOverlayService` /
 * `KeepAliveService` 各自抄了一遍 `createChannel()` 和 `buildNotification()`，
 * 四处几乎逐字相同，只有渠道名、重要级、标题、优先级不同。
 *
 * 重复的直接代价：改一处（比如补 `setOnlyAlertOnce`）要记着改四处，
 * 漏一处就出现「两个悬浮窗行为不一致」这种玄学 bug。
 *
 * ## 为什么不是抽象基类
 *
 * 四个服务的**生命周期**差别太大（一个要画悬浮窗、一个要闪屏、一个只挂着），
 * 强行抽 `abstract class` 会逼着每个服务重排 `onStartCommand` / `onCreate`，
 * 收益不抵风险。真正重复的只有「渠道 + 通知」这一层，就只抽这一层。
 *
 * ## 参数都显式传，不用默认值糊
 *
 * 渠道 **id / 名称 / 重要级** 是用户可见的：Android 建过渠道之后再改名称或
 * 重要级**不会生效**（除非卸载重装），所以这些值必须保持与原来逐字一致，
 * 由调用方显式传入而不是在基类里猜。
 */
object ForegroundServiceSupport {

    /**
     * 幂等创建通知渠道（已存在则不动）。
     *
     * 与原来四处实现的行为一致：Android O 以下直接返回；已存在则跳过创建
     * （重复创建会覆盖用户手动改过的渠道设置）。
     *
     * @param showBadge 是否显示桌面角标。默认 `true` 与 Android 默认一致 ——
     *   三个悬浮窗/保活渠道原来显式关掉了，`alert_flash` 没有关。
     */
    fun ensureChannel(
        context: Context,
        channelId: String,
        name: String,
        importance: Int,
        description: String? = null,
        showBadge: Boolean = true,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (mgr.getNotificationChannel(channelId) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(channelId, name, importance).apply {
                if (description != null) this.description = description
                setShowBadge(showBadge)
            },
        )
    }

    /**
     * 前台服务的常驻通知。
     *
     * 点击后打开 App；内容与图标与原四处实现一致
     * （`ic_lock_idle_alarm` + 「点击回到应用」的 PendingIntent）。
     */
    fun foregroundNotification(
        context: Context,
        channelId: String,
        title: String,
        text: String,
        priority: Int,
        ongoing: Boolean = true,
        onlyAlertOnce: Boolean = false,
        showWhen: Boolean = true,
    ): Notification {
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pi = open?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return NotificationCompat.Builder(context, channelId)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setOngoing(ongoing)
            .apply { if (onlyAlertOnce) setOnlyAlertOnce(true) }
            .apply { if (!showWhen) setShowWhen(false) }
            .setPriority(priority)
            .apply { if (pi != null) setContentIntent(pi) }
            .build()
    }
}
