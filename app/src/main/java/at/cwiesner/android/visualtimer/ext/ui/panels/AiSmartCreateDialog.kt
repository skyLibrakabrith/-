package at.cwiesner.android.visualtimer.ext.ui.panels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.cwiesner.android.visualtimer.ext.llm.SmartCreatePlan
import at.cwiesner.android.visualtimer.ext.ui.common.AiPromptDialog

/**
 * 「加计时器」的 AI 懒人版入口。
 *
 * ## 为什么是这个形态
 *
 * 原来的「加计时器」先让用户选模式（轮盘 / 精确 / 截止时刻），
 * 再自己填时长 —— 也就是**先教概念、再干活**。
 * 懒人版反过来：用户只描述想干什么（"写周报" / "准备面试"），
 * 由模型判断这是
 * - **一件事** → 直接建一个倒计时（时长也由模型估）
 * - **一条多步流程** → 走现有的「排序 → 估时 → 建序列」流程
 *
 * 判断不出来的情况（模型没给 JSON / 没给时长）会显示错误并让用户重试，
 * 不会凭空造一个时长出来。
 *
 * 手动创建（轮盘 / 精确 / 截止时刻）没有消失，挪到了长按底栏「面板」的
 * 「手动创建倒计时」里 —— 老用户找不到按钮时去那里。
 */
@Composable
fun AiSmartCreateDialog(
    panelId: Long?,
    onDismiss: () -> Unit,
    onPlan: (SmartCreatePlan) -> Unit,
) {
    AiPromptDialog(
        title = "✨ 加计时器",
        hint = "用一句话描述要做的事，例如：写周报 / 准备面试",
        actionLabel = "生成",
        showTuning = true,
        // 按面板分开存草稿，和「整理念头」一致
        draftKey = "smart:${panelId ?: 0L}",
        run = { ai, text, t -> ai.smartCreate(text, t.granularity, t.difficulty, t.context) },
        renderPreview = { plan ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (plan) {
                    is SmartCreatePlan.SingleTimer -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("一个计时器", fontSize = 13.sp)
                            Text(
                                plan.label + " · " + plan.minutes + " 分钟",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    is SmartCreatePlan.Sequence -> {
                        val total = plan.groups.sumOf { g -> g.items.sumOf { it.minutes } }
                        Text("一条 ${plan.groups.size} 组的流程", fontSize = 13.sp)
                        plan.groups.forEach { g ->
                            Text(
                                "【" + g.name + "】",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            g.items.forEach { s ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "· " + s.title,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        s.minutes.toString() + " 分",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        Text(
                            "合计 $total 分钟 · 下一步可以调顺序和时长",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        },
        onApply = onPlan,
        onDismiss = onDismiss,
    )
}
