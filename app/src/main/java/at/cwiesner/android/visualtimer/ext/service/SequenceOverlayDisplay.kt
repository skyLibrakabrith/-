package at.cwiesner.android.visualtimer.ext.service

import at.cwiesner.android.visualtimer.ext.domain.dialOuterFraction

/**
 * 序列悬浮窗「圆盘该显示什么」的纯计算。
 *
 * ## 为什么单独抽出来
 *
 * 悬浮窗本身是纯 View 代码、跑在 Service 里，单测碰不到；而这里真正容易错的
 * 是**显示规则**：
 * - 倒计时态：扇形比例 = 剩余 / 总时长，中央 = 剩余时间
 * - 阶段走完（等确认）：扇形画满整圈（不是清零），中央换成正计时 `+MM:SS`
 * - 超时/等确认时外沿要有一段**转动的弧**，一圈 **15 分钟**
 *   （用户要求：「计时时间到以后所有正计时圆弧走一圈改成十五分钟」）——
 *   弧的位置本身就是"超时多久"的读数，不是匀速装饰
 *
 * 抽成纯函数后这些规则都能用单测钉住，Service 里只剩下 set 字段。
 */
internal data class SequenceOverlayDisplay(
    /** 卡片顶部：序列名（暂停时带后缀）。 */
    val title: String,
    /** 卡片底部：阶段名（含「第 N 阶段」/ 暂停 / 完成提示），由 TextView 负责省略。 */
    val stepText: String,
    /** 圆盘中央文字。 */
    val label: String,
    /** 扇形剩余比例 0..1。 */
    val progress: Float,
    /** 是否要画转动的弧（超时 / 等确认）。 */
    val spinning: Boolean,
    /** 转动弧的位置 0..1；一圈 = 15 分钟。 */
    val spinFraction: Float,
    /** 是否已超时（卡片背景切告警色）。 */
    val overdue: Boolean,
)

internal object SequenceOverlayDisplayMap {

    fun of(
        sequenceName: String,
        stepCaption: String,
        countdownText: String,
        awaitingConfirm: Boolean,
        paused: Boolean,
        overdue: Boolean,
        remainingMillis: Long,
        totalMillis: Long,
        elapsedMillis: Long,
        overtimeMillis: Long,
    ): SequenceOverlayDisplay {
        // 暂停必须显式写出来：否则数字冻在那里，用户分不清是暂停了还是卡住了
        val title = if (paused) "$sequenceName · 已暂停" else sequenceName

        if (awaitingConfirm) {
            // 阶段已经走完，在等用户点「下一阶段」：
            // 扇形画满（不是清零 —— 清零看着像还没开始），中央显示正计时，
            // 外沿按"已经过去多久"转圈（超时后按超时时长，否则按正计时时长）
            val sinceMillis = if (overdue) overtimeMillis else elapsedMillis
            return SequenceOverlayDisplay(
                title = title,
                stepText = stepCaption,
                label = "+" + formatMmSs(elapsedMillis),
                progress = 1f,
                spinning = true,
                spinFraction = spinFractionOf(sinceMillis),
                overdue = overdue,
            )
        }

        return SequenceOverlayDisplay(
            title = title,
            stepText = stepCaption,
            label = countdownText,
            progress = dialOuterFraction(remainingMillis, totalMillis),
            // 倒计时阶段不转圈：数字本身在动，再转弧是干扰
            spinning = false,
            spinFraction = 0f,
            overdue = overdue,
        )
    }

    /**
     * 转圈弧的位置：一圈 15 分钟。
     *
     * 取模是为了超过 15 分钟后再绕一圈 —— 弧不能停在某个角度不动，
     * 否则用户分不清"还在走"还是"卡住了"。
     */
    fun spinFractionOf(sinceMillis: Long): Float =
        OverlayDialView.spinFractionFor(sinceMillis)

    /** 正计时读数 `MM:SS`（超过 1 小时用 `H:MM:SS`）。 */
    internal fun formatMmSs(millis: Long): String {
        val total = (millis / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
