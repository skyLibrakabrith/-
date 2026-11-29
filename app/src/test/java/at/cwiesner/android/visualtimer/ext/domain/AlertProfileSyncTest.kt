package at.cwiesner.android.visualtimer.ext.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 改提醒配置时的运行时同步（架构评审 §2.14）。
 *
 * ## 修的是什么
 *
 * 到点时的振动/闪烁/声音是按**运行时里的** `alertProfileId` 去查 `AlertProfile` 的。
 * 而列表右侧「提醒类型」按钮原来只 `db.timerDao().upsert(...)` ——
 * 只写库、不同步运行时。
 *
 * 于是用户在一次计时**进行中**换了提醒类型，这一次到点仍然按**旧配置**响；
 * 用户改完发现没变，会以为选择没保存。
 */
class AlertProfileSyncTest {

    private fun runtime(alertProfileId: Long? = null) = TimerRuntime(
        timerId = 1L,
        label = "测试",
        totalMillis = 300_000L,
        remainingMillis = 200_000L,
        running = true,
        deadlineEpochMillis = null,
        alertProfileId = alertProfileId,
        startedAt = 1L,
    )

    @Test
    fun `改提醒配置会同步到运行时`() = runTest {
        val runner = PanelRunner(backgroundScope)
        runner.applyRestored(listOf(runtime(alertProfileId = null)))

        runner.updateAlertProfile(1L, 7L)

        assertEquals("运行时必须跟着换配置", 7L, runner.get(1L)!!.alertProfileId)
    }

    @Test
    fun `从有配置改回默认`() = runTest {
        val runner = PanelRunner(backgroundScope)
        runner.applyRestored(listOf(runtime(alertProfileId = 7L)))

        runner.updateAlertProfile(1L, null)

        assertNull("选回「默认」时运行时也要清空", runner.get(1L)!!.alertProfileId)
    }

    @Test
    fun `其他字段不受影响`() = runTest {
        val runner = PanelRunner(backgroundScope)
        runner.applyRestored(listOf(runtime(alertProfileId = 7L)))
        val before = runner.get(1L)!!

        runner.updateAlertProfile(1L, 9L)

        val after = runner.get(1L)!!
        assertEquals(before.label, after.label)
        assertEquals(before.totalMillis, after.totalMillis)
        assertEquals(before.remainingMillis, after.remainingMillis)
        assertEquals("正在跑的状态不能被改配置打断", true, after.running)
    }

    @Test
    fun `运行时不存在时安全返回`() = runTest {
        val runner = PanelRunner(backgroundScope)
        // 不该抛异常
        runner.updateAlertProfile(999L, 3L)
        assertNull(runner.get(999L))
    }
}
