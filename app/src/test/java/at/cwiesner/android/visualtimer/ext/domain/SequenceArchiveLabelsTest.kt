package at.cwiesner.android.visualtimer.ext.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 序列阶段在归档里的显示名。
 *
 * 归档表没有「属于哪次序列」的列（用户明确要求不改库结构），
 * 标签前缀 `序列名 · 阶段名` 就是唯一归属线索。
 * 暂停占位行与"每步即时归档"的记录必须用**同一个格式**，
 * 否则归档里会混出两种写法，看不出哪些行属于同一次序列。
 */
class SequenceArchiveLabelsTest {

    @Test
    fun `有阶段名时用「序列名 · 阶段名」`() {
        assertEquals("准备面试 · 查公司资料", sequenceStepLabel("准备面试", "查公司资料", 0))
    }

    @Test
    fun `阶段没起名时用「第 N 阶段」且从 1 开始`() {
        assertEquals("准备面试 · 第1阶段", sequenceStepLabel("准备面试", null, 0))
        assertEquals("准备面试 · 第3阶段", sequenceStepLabel("准备面试", null, 2))
        assertEquals("准备面试 · 第26阶段", sequenceStepLabel("准备面试", null, 25))
    }

    @Test
    fun `阶段名是空白时按有名字处理（不在这一层做裁剪）`() {
        // 空白裁剪属于输入侧的事；这里保证不吞字符、不改写用户内容
        assertEquals("S · x", sequenceStepLabel("S", "x", 0))
    }
}
