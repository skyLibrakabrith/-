package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 悬浮窗的显示策略。
 *
 * 这里钉死两个真实 bug：
 *
 * 1. **僵尸圆盘**：原来 `filter { it.running || it.expired }`，而 `expired`
 *    是历史事实，于是一个已停止的倒计时永远留在悬浮窗显示 `0s`。
 * 2. **结构复用误判**：空列表分支没把 `box.tag` 归零，导致空态之后
 *    "再来一个计时器"时走进增量分支，对着 TextView 做 cast 然后静默失败。
 */
class OverlayPolicyTest {

    private fun runtime(
        id: Long,
        running: Boolean,
        remainingMillis: Long = 60_000L,
        totalMillis: Long = 300_000L,
        overdueMillis: Long = 0L,
    ) = TimerRuntime(
        timerId = id,
        label = "t$id",
        totalMillis = totalMillis,
        remainingMillis = remainingMillis,
        running = running,
        deadlineEpochMillis = null,
        overdueMillis = overdueMillis,
        startedAt = 1L,
    )

    // ---------------- 显示哪些 ----------------

    @Test
    fun `只显示运行中的计时器`() {
        val list = listOf(runtime(1, running = true), runtime(2, running = true))
        assertEquals(listOf(1L, 2L), overlayTimersOf(list).map { it.timerId })
    }

    @Test
    fun `已停止但 expired 的不显示`() {
        // 关键回归：剩余为 0 且已停止 → expired 恒为 true，但它是死数据
        val stoppedExpired = runtime(1, running = false, remainingMillis = 0L)
        assertTrue("前提：它确实 expired", stoppedExpired.expired)
        assertEquals(emptyList<Long>(), overlayTimersOf(listOf(stoppedExpired)).map { it.timerId })
    }

    @Test
    fun `超时中仍在运行的要显示`() {
        // isOverdue = expired && running，被 running 覆盖
        val overdueRunning = runtime(1, running = true, remainingMillis = 0L, overdueMillis = 90_000L)
        assertTrue("前提：它确实超时中", overdueRunning.isOverdue)
        assertEquals(listOf(1L), overlayTimersOf(listOf(overdueRunning)).map { it.timerId })
    }

    @Test
    fun `暂停的不显示`() {
        // 暂停 = running false，悬浮窗是"正在运行"的视图
        val paused = runtime(1, running = false)
        assertEquals(emptyList<Long>(), overlayTimersOf(listOf(paused)).map { it.timerId })
    }

    @Test
    fun `正计时在运行时显示`() {
        val sw = runtime(1, running = true, remainingMillis = 5_000L, totalMillis = 0L)
        assertEquals(listOf(1L), overlayTimersOf(listOf(sw)).map { it.timerId })
    }

    @Test
    fun `最多只取 6 个`() {
        val many = (1L..10L).map { runtime(it, running = true) }
        assertEquals(OVERLAY_MAX_DIALS, overlayTimersOf(many).size)
        assertEquals("应取前 6 个", listOf(1L, 2L, 3L, 4L, 5L, 6L), overlayTimersOf(many).map { it.timerId })
    }

    @Test
    fun `空输入返回空`() {
        assertEquals(emptyList<TimerRuntime>(), overlayTimersOf(emptyList()))
    }

    // ---------------- 结构能否复用 ----------------

    @Test
    fun `结构与数量都匹配时复用`() {
        assertTrue(shouldReuseOverlayStructure(tag = 3, childCount = 1, rows = 1, shownSize = 3))
        assertTrue(shouldReuseOverlayStructure(tag = 6, childCount = 2, rows = 2, shownSize = 6))
    }

    @Test
    fun `数量变了就重建`() {
        assertFalse(shouldReuseOverlayStructure(tag = 3, childCount = 1, rows = 1, shownSize = 2))
    }

    @Test
    fun `行数变了就重建`() {
        assertFalse(shouldReuseOverlayStructure(tag = 6, childCount = 1, rows = 2, shownSize = 6))
    }

    @Test
    fun `空态之后必须重建`() {
        // 回归：空列表分支把 tag 归零，随后 shownSize >= 1 → 必须重建。
        // 不重建的话会对着「暂无运行中的计时器」那个 TextView 做增量更新。
        assertFalse(shouldReuseOverlayStructure(tag = 0, childCount = 1, rows = 1, shownSize = 1))
    }

    @Test
    fun `rows 为 0 时不复用`() {
        assertFalse(shouldReuseOverlayStructure(tag = 0, childCount = 0, rows = 0, shownSize = 0))
    }

    @Test
    fun `tag 为 null（从未建过）不复用`() {
        assertFalse(shouldReuseOverlayStructure(tag = null, childCount = 1, rows = 1, shownSize = 1))
    }
}
