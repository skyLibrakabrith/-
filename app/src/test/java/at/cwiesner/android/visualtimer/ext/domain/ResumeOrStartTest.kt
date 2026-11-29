package at.cwiesner.android.visualtimer.ext.domain

import at.cwiesner.android.visualtimer.ext.ui.panels.shouldResumeInsteadOfStart
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全屏页中央按钮：「继续」还是「开始」。
 *
 * ## 钉死的语义
 *
 * 判据只有一条：**运行时存在且当前没在跑**（= 暂停中）→ 继续。
 *
 * 坑在 `expired`：它是「曾经到过点」的历史事实，**暂停后仍为 true**。
 * 若拿它判断，「已超时 → 暂停 → 点中央按钮」会落到 `start()`（= 重置），
 * 和网格上同一操作给出相反结论。这个 bug 历史上真实发生过，
 * 所以这里专门有一条「已超时后暂停」的用例。
 */
class ResumeOrStartTest {

    private fun runtime(
        running: Boolean,
        remainingMillis: Long = 60_000L,
        totalMillis: Long = 300_000L,
        overdueMillis: Long = 0L,
    ) = TimerRuntime(
        timerId = 1L,
        label = "测试",
        totalMillis = totalMillis,
        remainingMillis = remainingMillis,
        running = running,
        deadlineEpochMillis = null,
        overdueMillis = overdueMillis,
        startedAt = 1L,
    )

    @Test
    fun `不存在运行时 → 开始`() {
        assertFalse(shouldResumeInsteadOfStart(null))
    }

    @Test
    fun `正在跑 → 开始（等价于重开一轮）`() {
        assertFalse(shouldResumeInsteadOfStart(runtime(running = true)))
    }

    @Test
    fun `暂停中 → 继续`() {
        assertTrue(shouldResumeInsteadOfStart(runtime(running = false)))
    }

    @Test
    fun `已超时后暂停 → 继续，不能重置`() {
        // 关键回归：expired 为 true 但 running 为 false
        val overduePaused = runtime(
            running = false,
            remainingMillis = 0L,
            overdueMillis = 90_000L,
        )
        assertTrue("前提：它确实 expired", overduePaused.expired)
        assertTrue("必须走继续，否则点一下就把超时记录重置了", shouldResumeInsteadOfStart(overduePaused))
    }

    @Test
    fun `已超时且仍在跑 → 开始`() {
        val overdueRunning = runtime(running = true, remainingMillis = 0L, overdueMillis = 5_000L)
        assertTrue("前提：它确实在超时中", overdueRunning.isOverdue)
        assertFalse(shouldResumeInsteadOfStart(overdueRunning))
    }

    @Test
    fun `正计时暂停 → 继续`() {
        val sw = runtime(running = false, remainingMillis = 5_000L, totalMillis = 0L)
        assertTrue(shouldResumeInsteadOfStart(sw))
    }
}
