package at.cwiesner.android.visualtimer.ext.domain

/**
 * 导航层发给页面的「自增信号」要不要处理？
 *
 * ## 为什么要这个判据
 *
 * 底部导航的「已在当前页时再点一次」用**自增计数**表示（`tick++`）：
 * 面板页切卡片/列表、警报页切振动/铃声都是这个模式。
 *
 * 坑在于：tick 由导航层 `remember` 持有，**只要用户切过一次，它就永远 > 0**。
 * 于是页面写成 `if (tick > 0) 切换视图` 时，每次从别的标签切回来、页面重建、
 * `LaunchedEffect` 首次执行，都会**再切一次** ——
 * 表现就是「切一次换一次」，用户看到的视图跟自己上次留下的一致。
 *
 * 正确做法是页面自己记住「处理到哪一次」：
 *
 * ```kotlin
 * var lastHandled by rememberSaveable { mutableIntStateOf(signal) } // 初值 = 当前信号
 * LaunchedEffect(signal) {
 *     if (shouldHandleToggle(signal, lastHandled)) {
 *         lastHandled = signal
 *         // 真正切换
 *     }
 * }
 * ```
 *
 * 初值取当前信号，保证「首次组合不触发」；`rememberSaveable` 保证切标签重建后
 * 不会把旧信号当新信号重放。
 *
 * 面板页（`PanelsScreen`）与警报页（`AlertsScreen`）共用这一条判据 ——
 * 两边都在同一个坑里摔过，所以收成一处，避免第三次踩。
 */
fun shouldHandleToggle(signal: Int, lastHandled: Int): Boolean = signal != lastHandled
