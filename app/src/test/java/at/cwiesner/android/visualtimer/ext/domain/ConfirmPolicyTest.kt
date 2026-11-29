package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「删除前二次确认」的开关语义。
 *
 * 需求原话：「设置里的二次确认开关作用于**所有**二次确认，并可以单独开关。」
 *
 * 所以取用两个条件**都满足**才弹确认框：
 * - 总开关 [SettingsRepo.confirmBeforeDelete]（默认开）
 * - 该类删除被单独勾选（默认全选）
 */
class ConfirmPolicyTest {

    @Test
    fun `总开关关掉后一律不问`() {
        ConfirmTarget.entries.forEach { target ->
            assertFalse(
                "总开关关闭时 $target 也不该问",
                shouldConfirmDelete(master = false, target = target, enabled = ALL_CONFIRM_TARGETS),
            )
        }
    }

    @Test
    fun `默认全开时每一类都问`() {
        ConfirmTarget.entries.forEach { target ->
            assertTrue(
                "默认配置下 $target 应该问",
                shouldConfirmDelete(master = true, target = target, enabled = ALL_CONFIRM_TARGETS),
            )
        }
    }

    @Test
    fun `可以单独关掉某一类`() {
        val onlyCard = ALL_CONFIRM_TARGETS - ConfirmTarget.TimerBatch
        assertTrue(shouldConfirmDelete(true, ConfirmTarget.TimerCard, onlyCard))
        assertFalse("批量删除被单独关掉", shouldConfirmDelete(true, ConfirmTarget.TimerBatch, onlyCard))
        assertTrue(shouldConfirmDelete(true, ConfirmTarget.Panel, onlyCard))
    }

    @Test
    fun `全部单关等价于都不问`() {
        ConfirmTarget.entries.forEach { target ->
            assertFalse(shouldConfirmDelete(true, target, emptySet()))
        }
    }

    @Test
    fun `编码解码往返一致`() {
        val subset = setOf(ConfirmTarget.TimerCard, ConfirmTarget.Sequence)
        assertEquals(subset, decodeConfirmTargets(encodeConfirmTargets(subset)))
        assertEquals(ALL_CONFIRM_TARGETS, decodeConfirmTargets(encodeConfirmTargets(ALL_CONFIRM_TARGETS)))
        assertEquals(emptySet<ConfirmTarget>(), decodeConfirmTargets(encodeConfirmTargets(emptySet())))
    }

    @Test
    fun `键不存在默认全开，空串表示全关`() {
        assertEquals("新装用户默认全问", ALL_CONFIRM_TARGETS, decodeConfirmTargets(null))
        assertEquals("用户主动全关", emptySet<ConfirmTarget>(), decodeConfirmTargets(""))
        assertEquals("空白也算全关", emptySet<ConfirmTarget>(), decodeConfirmTargets("   "))
    }

    @Test
    fun `旧版本残留的非法名字被忽略`() {
        val parsed = decodeConfirmTargets("TimerCard,NotARealTarget,Panel")
        assertEquals(setOf(ConfirmTarget.TimerCard, ConfirmTarget.Panel), parsed)
    }
}
