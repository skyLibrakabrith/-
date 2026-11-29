package at.cwiesner.android.visualtimer.ext.domain

/**
 * 表盘外圈填充比例。
 *
 * ## 为什么不是一个简单的 `remaining / total`
 *
 * 正计时的 `totalMillis` 恒为 0（表示"没有终点"），分母为 0 时若直接返回 0，
 * **圆环永远空着、一动不动** —— 用户报的「正计时没轮盘动画」就是这个。
 *
 * 正计时拿不到"剩余比例"，所以改成按固定周期转圈：**30 分钟一圈**。
 * 这样"还在走"在视觉上是持续的，也能凭弧长读出已经走了多久。
 *
 * 内圈（1 分钟一圈）用 [dialInnerFraction]。
 *
 * ## 三处共用
 *
 * - 面板/全屏页的 `PieTimerView`（`ui/wheel/WheelTimerView.kt`）
 * - 悬浮窗的 `OverlayDialView`（`service/TimerOverlayService.kt` 传入）
 * - 分组/序列卡片
 *
 * 之前这几处各写各的 `remaining / total`，正计时的 bug 就同时存在于表和悬浮窗。
 * 抽成一个函数，改一处即可全改。
 *
 * @param elapsedOrRemaining 倒计时传**剩余**，正计时传**已计时长**
 * @param totalMillis 倒计时的总时长；正计时为 0 或负数
 */
fun dialOuterFraction(elapsedOrRemaining: Long, totalMillis: Long): Float {
    if (totalMillis > 0L) {
        return (elapsedOrRemaining.toFloat() / totalMillis).coerceIn(0f, 1f)
    }
    // 正计时：30 分钟一圈
    if (elapsedOrRemaining <= 0L) return 0f
    val f = (elapsedOrRemaining % STOPWATCH_RING_MILLIS).toFloat() / STOPWATCH_RING_MILLIS
    // 正好整圈时显示满圈（否则走完 30 分钟瞬间变空，像被重置）
    return if (f == 0f) 1f else f
}

/**
 * 表盘内圈填充比例。
 *
 * - 倒计时：长时长按小时、短时长按分钟一格
 * - 正计时：**固定 1 分钟一圈**（秒针感，肉眼可见在走）
 */
fun dialInnerFraction(elapsedOrRemaining: Long, totalMillis: Long): Float {
    if (totalMillis > 0L) {
        val unit = if (totalMillis >= 3_600_000L) 3_600_000L else 60_000L
        return ((elapsedOrRemaining % unit).toFloat() / unit).coerceIn(0f, 1f)
    }
    if (elapsedOrRemaining <= 0L) return 0f
    return (elapsedOrRemaining % 60_000L).toFloat() / 60_000L
}

/** 正计时外圈一圈的时长。 */
const val STOPWATCH_RING_MILLIS: Long = 30 * 60_000L

/**
 * 表盘拖拽能设定的**最长时长（分钟）**。
 *
 * 这个值原来以 `maxMinutes = 60` 的形式**散落在 5 个文件里各写一遍**
 * （`PanelDialogs` / `TimerCells`×2 / `TimerFocusScreen` / `TimerGroupCell`）——
 * 正是架构评审 §2.8 说的"时长上限三套口径"。改一处忘一处，
 * 就会出现「某个入口能拖到 90 分钟、另一个只到 60」这种不一致。
 *
 * 注意它只约束**拖拽/滚轮的量程**，不约束计时器已有的时长：
 * 一个 2 小时的计时器照样按比例画盘面（进度是比值，与量程无关）。
 */
const val DIAL_MAX_DRAG_MINUTES: Int = 60
