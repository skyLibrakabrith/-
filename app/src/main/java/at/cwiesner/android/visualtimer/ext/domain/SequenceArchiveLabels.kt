package at.cwiesner.android.visualtimer.ext.domain

/**
 * 序列阶段在归档里的显示名：`序列名 · 阶段名`。
 *
 * ## 为什么必须统一
 *
 * 归档表 `timer_sessions` 没有「属于哪次序列」的列（用户明确要求**不改库结构**、
 * 沿用标签前缀区分）。于是这个前缀就成了唯一的归属线索：
 * - 序列暂停时的 `ongoing` 占位行
 * - 每走完一个阶段即时写入的那条记录
 *
 * 两处各写一遍格式，迟早写歪（一边 `a · b`、一边 `a-b`），归档里就看不出
 * 哪些行属于同一次序列了。所以收敛成这一个函数。
 *
 * 阶段没起名时用「第 N 阶段」，与占位行的既有格式一致。
 */
fun sequenceStepLabel(sequenceName: String, stepLabel: String?, stepIndex: Int): String =
    sequenceName + " · " + (stepLabel ?: "第" + (stepIndex + 1) + "阶段")
