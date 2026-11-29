package at.cwiesner.android.visualtimer.ext.domain

/**
 * 悬浮窗要显示哪些计时器、以及什么时候可以走「只改数值」的增量刷新。
 *
 * 抽成纯函数是为了能单测 —— 真正的实现在 `TimerOverlayService` 里，
 * 那是个 `Service`，JVM 单测跑不起来。这两个判断都出过 bug（见下）。
 */

/** 悬浮窗最多显示几个圆盘（两行三列）。 */
const val OVERLAY_MAX_DIALS: Int = 6

/**
 * 悬浮窗里该显示的计时器。
 *
 * ## 只取 `running`，不能用 `running || expired`
 *
 * 原来写的是 `filter { it.running || it.expired }`，而 `expired` 是
 * **历史事实**（曾经到过点，暂停/停止后仍为 true）。于是一个已经停止的倒计时
 * 会永远留在悬浮窗里显示 `0s` —— 用户实测看到两张「0s / 5分」的僵尸圆盘。
 *
 * 更关键的是**与服务的起停口径不一致**：`ExtApplication` 用
 * `count { it.running }` 决定 start/stop，所以服务在跑，但里面画着不跑的东西。
 *
 * 「超时中」不需要单独判断：`isOverdue = expired && running`，已被 `running` 覆盖。
 */
fun overlayTimersOf(runtimes: Collection<TimerRuntime>): List<TimerRuntime> =
    runtimes.filter { it.running }.take(OVERLAY_MAX_DIALS)

/**
 * 增量刷新前判断视图结构是否还能复用。
 *
 * ## 为什么需要这个判断（真实 bug）
 *
 * 增量的前提是「每个 child 都是 `LinearLayout`，里面装的都是 `OverlayDialView`」。
 * 而空列表分支会 `removeAllViews()` 然后塞一个「暂无运行中的计时器」的 `TextView`，
 * **却忘了把 `box.tag` 归零**。于是「清空 → 再次有 1 个计时器」时：
 *
 * ```
 * childCount = 1 == rows = 1        ✓
 * box.tag    = 上一批的 size        ✓   ← 假象
 * ```
 *
 * 两个数字都对，走进增量分支，`getChildAt(0) as? LinearLayout` 对 `TextView` 失败
 * → `continue` → **什么都不刷新，界面永远卡在「暂无运行中的计时器」**。
 *
 * 修法两头都做：空列表时把 tag 归零（根因），再在这里显式要求 `tag` 等于本次数量
 * （防御）。`tag == 0` 与 `shownSize >= 1` 必然不等，所以空态之后一定重建。
 *
 * @param tag 视图树当前的 `box.tag`（记录已建了几个表盘）
 * @param childCount `box` 现有子视图数（行数）
 * @param rows 本次需要的行数
 * @param shownSize 本次要显示的计时器数量（调用方保证 >= 1）
 */
fun shouldReuseOverlayStructure(
    tag: Any?,
    childCount: Int,
    rows: Int,
    shownSize: Int,
): Boolean = rows > 0 && tag == shownSize && childCount == rows
