package at.cwiesner.android.visualtimer.ext.domain

import at.cwiesner.android.visualtimer.ext.data.TimerKind
import at.cwiesner.android.visualtimer.ext.data.TimerSession

/**
 * 把「一个跑完的阶段」转成一条待写入的归档行。
 *
 * ## 抽出来的原因
 *
 * 归档写入点是 `ExtApplication` 里的一个 lambda，跑在 Android 环境里、依赖 Room，
 * 单测碰不到。但这里真正容易错的是**换算**：
 * - 区间怎么摆（`endedAt` = 结算那一刻，`startedAt` 往前推实际用时）
 * - 标签必须带「序列名 · 阶段名」前缀（归档表没有归属列，只靠它区分）
 * - 太短的阶段要按 [ArchiveRules] 挡掉，避免跳步刷出一堆 0 秒记录
 * - `completed` 的判据是「实际 >= 计划」
 *
 * 把这段换算抽成纯函数后，上面每一条都能用单测钉住；
 * 调用方只剩下"拿到非 null 就 insert"这一句。
 */
object SequenceStepArchive {

    /**
     * @param sequenceName 所属序列名（用于标签前缀）
     * @param nowMillis 结算时刻（`System.currentTimeMillis()`）
     * @return 要写入的行；该阶段太短不值得归档时返回 null
     */
    fun build(
        run: StepRun,
        sequenceName: String,
        nowMillis: Long,
    ): TimerSession? {
        val planned = run.step.durationMillis
        if (!ArchiveRules.shouldArchive(
                stopwatch = false,
                elapsedMillis = run.actualMillis,
                plannedMillis = planned,
            )
        ) {
            return null
        }
        return TimerSession(
            label = sequenceStepLabel(sequenceName, run.step.label, run.stepIndex),
            // 结算即落库：终点就是"这一步结束的那一刻"，起点往前推实际用时。
            // 阶段是串行执行，所以相邻两条不会重叠。
            startedAt = (nowMillis - run.actualMillis).coerceAtLeast(0L),
            endedAt = nowMillis,
            plannedMillis = planned,
            kind = TimerKind.Countdown.name,
            completed = run.actualMillis >= planned,
        )
    }
}
