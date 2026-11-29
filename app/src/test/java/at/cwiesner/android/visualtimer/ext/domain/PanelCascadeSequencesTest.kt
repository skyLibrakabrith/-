package at.cwiesner.android.visualtimer.ext.domain

import at.cwiesner.android.visualtimer.ext.data.StepSequence
import at.cwiesner.android.visualtimer.ext.ui.panels.sequencesToUnhook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 删除面板时「哪些序列要解除归属」的回归测试。
 *
 * ## 钉住的历史 bug
 *
 * `deletePanelCascade` 曾经用调用方作用域里的 `panelSequences`（= **当前选中面板**的
 * 序列）来解钩，而不是被删面板的序列。后果：
 *
 * > 删掉任何一个面板，当前面板的序列会全部被摘钩（`panelId = null`），
 * > 界面上再也找不到它们（序列行和步骤都还在库里）。
 *
 * 真机上踩到过：清理测试面板后，`Work` 面板上的 3 条序列全部消失。
 * 判据抽成纯函数 [sequencesToUnhook] 之后就能在这里钉死。
 */
class PanelCascadeSequencesTest {

    private fun seq(id: Long, panelId: Long?, name: String = "序列$id") =
        StepSequence(id = id, name = name, panelId = panelId)

    @Test
    fun `只返回被删面板的序列`() {
        val all = listOf(
            seq(1, panelId = 1),
            seq(2, panelId = 2),
            seq(3, panelId = 2),
            seq(4, panelId = null),
        )
        val result = sequencesToUnhook(all, deletedPanelId = 2)
        assertEquals(listOf(2L, 3L), result.map { it.id })
    }

    @Test
    fun `删面板不能波及当前面板的序列（历史 bug 回归）`() {
        // 场景：正在看面板 1，删掉面板 2。
        val all = listOf(seq(10, panelId = 1), seq(11, panelId = 1), seq(12, panelId = 2))
        val result = sequencesToUnhook(all, deletedPanelId = 2)
        assertEquals("只应解钩面板 2 的序列", listOf(12L), result.map { it.id })
        assertTrue(
            "面板 1 的序列绝不能被解钩",
            result.none { it.id == 10L || it.id == 11L },
        )
    }

    @Test
    fun `已经是未归属的序列不会被重复处理`() {
        val all = listOf(seq(20, panelId = null), seq(21, panelId = 3))
        val result = sequencesToUnhook(all, deletedPanelId = 3)
        assertEquals(listOf(21L), result.map { it.id })
    }

    @Test
    fun `目标面板没有序列时返回空`() {
        val all = listOf(seq(30, panelId = 1))
        assertTrue(sequencesToUnhook(all, deletedPanelId = 99).isEmpty())
    }
}
