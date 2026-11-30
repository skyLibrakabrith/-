# 架构与设计逻辑审查（Visual Timer Ext）

> 审查方式：**纯静态阅读**。
> 辅助手段：`tools/resolve.js`、`tools/unused2.js`、`tools/checkbraces.js`、`tools/kotlin_lint.js`。
>
> **原报告日期：2026-11-26**（当时 75 个 .kt / 约 14,570 行）。
> **复审日期：2026-11-29**，本机已具备完整构建链（JDK 17 + SDK + Gradle 8.11.1）,
> 可以真正编译、跑单测、装机验证。
> 当前被审代码：`app/src/main/java/.../ext/`，**97 个 .kt / 24,321 行**；
> 测试 **25 个文件 / 290 个 `@Test` / 4,478 行**。Room **version 11 / 12 个实体**。
>
> **本报告不建议引入 ViewModel / Hilt / Navigation-Compose / 多模块工程。**
> AGENTS.md 里"刻意精简依赖"的选择是对的，下面所有改法都在这个约束内可落地。

---

## 0. 复审状态（2026-11-29）

### 0.1 原报告自身的漂移

原报告说「本机无 JDK / SDK / Gradle，不能编译」，**这一条已经不再成立**：
现在可以编译、跑单测（290 个）、装机验证。

| 原报告写的 | 当前实际 |
|---|---|
| 75 个 .kt / 约 14,570 行 | **122 个（含 test）/ 28,799 行** |
| 无单元测试 | **25 个测试类 / 290 个 `@Test`** |
| Room 版本 7 | **version 11 / 12 个实体** |
| 61 个 Kotlin 文件 | 122 个（含 test） |

### 0.2 §2 设计问题的复审结论

逐条复核过。**大部分已在 2026-11-26 之后修复**：

| # | 问题 | 状态 | 证据 |
|---|---|---|---|
| 2.1 | 提前提醒全链路是死的 | ✅ 已修 | `attachLeadMinutes` / `leadAlerts` / `markFired` / `leadRowIdOf` 全接通（`ExtApplication:444,944,952`） |
| 2.2 | `AlertProfile` 只用 1/4 字段 | ✅ 已修 | 7 个字段全部有外部引用（`vibrationRepeatIndex`/`screenFlash`/`torchFlash`/`soundEnabled` 均被读） |
| 2.3 | 通知点了不停提醒 | ✅ 已修 | 文案原写「点击停止提醒」但实际只打开 App → 改为「点击回到应用处理」（`b1dc5c8`）。真正的"点通知即停"需加 `ACTION_DISMISS` 广播，属独立功能 |
| 2.4 | 改名会清掉运行时 | ✅ 已修 | 改名只调 `updateLabel`；时长变更走 `replaceTotal` 并保留 `running`（`PanelsScreen:1528-1558`，代码里有完整注释） |
| 2.5 | 「已过期」3 个判据给出相反结论 | ✅ 已修 | 判据收敛到 `PanelRunner.expired` / `isOverdue`，其余全走 `isOverdue` |
| 2.6 | 列表删除文案说"已删除"但只解除关联 | ✅ 已修 | 现在走 `deleteTimerRows` **真删**（级联清 ref / 组成员 / 提醒档 / 归档），代码里有完整注释 |
| 2.7 | 「组」功能入口不可达 | ⚠️ 可达但较深 | 点/长按组条目 → `editingGroupId`（`PanelsScreen:892,901`）；创建入口在**面板编辑器内**（`onCreateGroup`）。不是死代码，但普通用户不容易找到 |
| 2.8 | 时长上限三套口径 | ✅ 已修 | 实为 `maxMinutes = 60` **在 5 个文件各写一遍** → 抽成 `domain.DIAL_MAX_DRAG_MINUTES`（`2064555`） |
| 2.9 | 阈值色阶漂移 | ✅ 正确 | `thresholdMinutes` 与 `thresholdColors` 由**同一** `thresholds` 同序生成（`PanelState:119`），索引天然对齐；`paletteIndex` 有 `coerceIn`。配合 `9a24945` 的取档修复已正确 |
| 2.10 | 时长/时刻格式化 6 个实现 | ✅ 已修 | 收敛为 `DeadlineCalculator.formatRemaining` 一个 |
| 2.11 | 阈值模式下暂停仍变色 | ✅ 已修 | 删掉 `colorForRemaining` 里的 `if (!running) return Primary`；`colorForRemaining` 现在**不接收 `running`**（`9a24945`）。顺带发现并修了「只有最大阈值生效」的取档 bug |
| 2.12 | 序列暂停引擎有实现、UI 没入口 | ✅ 已修 | 全屏页有「暂停/继续」；且暂停现在会归档（`SequenceSessionArchiver`） |
| 2.13 | 三个设置项存得有、读得没有 | ✅ 已修 | 23 个设置项里仅 `ready`（内部标志）无外部引用 |
| 2.14 | 改提醒配置后运行中的计时器仍用旧配置 | ✅ 已修 | 两处入口只写库不同步运行时 → 新增 `PanelRunner.updateAlertProfile` 并在「提醒类型」按钮与编辑对话框两处调用（`4c4f375`） |
| 2.15 | 两条创建路径字段规则不同 | ✅ 已修 | 首页 `createTimer` 漏了 `locked` → 首页快速创建的 DDL 变成可编辑；补 `locked = kind == TimerKind.Deadline`（`21edf2b`） |
| 2.16 | `locked` 回填在写回路径被抹掉 | ⚠️ 部分 | `PanelsScreen:1548` 有 `keepDeadline && editingTimer.locked` 保护，仍需实测 |
| 2.17 | `timeoutAutoAdvance` 是死字段 | 🔕 保留 | 确认无任何代码读它驱动行为。产品决定是「超时后必须用户点击」，所以**不该实现**；字段留着只为备份 schema 兼容，KDoc 已写明（`9a24945`） |
| 2.18 | 删除父删子留、孤儿行 | 🔕 已缓解 | 刻意**不用** FK 级联（避免误伤历史/快照），改为启动时 `deleteOrphanSteps()`（`ExtApplication:407`）+ 快照/暂停区间 `deleteOrphans()` 清理。设计选择，不是遗漏 |
| 2.19 | Room 迁移链 / 降级清库风险 | ⚠️ 仍存在 | `fallbackToDestructiveMigrationOnDowngrade` 保留（见 AGENTS.md 已知问题 #1） |
| 2.20 | 跨层循环依赖 `panels/` ↔ `ui/` | ✅ 已修 | `panels/PanelState.kt` → `ui/panels/PanelState.kt`（它只被 `PanelsScreen` 用），`panels/` 目录清空，依赖变单向（`696284c`） |
| 2.21 | 运行时在进程重启后全部丢失 | 🔕 部分接受 | 快照恢复会还原剩余时间但一律 `running=false`（**刻意设计**，见 `ExtApplication:786`） |
| 2.22 | 静默吞异常没落实 | ✅ 已修（service/alarm） | 该两层「无日志且无理由」的 `runCatching` 已清零；其余层分类处理见提交 `bc62b0c` |
| 2.23 | 文档与代码漂移 | ✅ 本节 | 本表即为修复 |

### 0.3 §3 模块化问题的复审结论

| # | 问题 | 状态 |
|---|---|---|
| 3.1 | `ExtApplication` 承担 5 种职责 | ⚠️ 仍存在（现在 933 行） |
| 3.2 | 4 个前台服务各实现一遍同样东西 | ✅ 已修：抽出 `service/ForegroundServiceSupport.kt`，四份 → 一份（提交 `ed00fb1`） |
| 3.3 | `ui/` 直调 DAO；`PanelsScreen` 单函数巨型 | ⚠️ 部分：`PanelState` 已接线成为唯一数据源，但 `PanelsScreen` 仍是巨型单函数 |
| 3.4 | `PanelState` 是死代码 | ✅ 已修：`PanelsScreen:123` 使用 `rememberPanelState()` |
| 3.5 | 职责错位的类 | 未复核（原报告未逐个点名，无法机械对照） |
| 3.6 | `domain/` 被 UI 打穿 | ✅ 已修：`domain/` 对 `ui/` 的 import **为 0**（实测） |
| 3.7 | 备份存两份面板顺序、只读一份 | ⚠️ 仍存在（冗余但当前一致）：导出同时写 `PanelDto.timerRefs` 的**列表顺序**与 `PanelTimerRefDto.order`；导入走 `timerRefs` 列表（`BackupManager:231`）。两者不一致时会静默用列表顺序。改动涉及备份 schema，暂不动 |

### 0.4 本轮（2026-11-29）新增的修复

| 提交 | 内容 |
|---|---|
| `99f1b04` | 表盘比例抽成 `domain/DialFractions.kt`，修好**正计时圆环三处都不显示**（面板/全屏/悬浮窗） |
| `689968a` | `domain/OverlayPolicy.kt`：悬浮窗只显示运行中的计时器（修僵尸圆盘）；修结构复用误判 |
| `ed00fb1` | `ForegroundServiceSupport`：四个服务的通知样板四份 → 一份 |
| `bc62b0c` | service/alarm 静默异常收口（分三类处理，不是一刀切） |
| `3366dbe` | 本文档首次逐条复审（§0） |
| `0fd914b` | `ENGINEERING_PITFALLS.md` 补 6 条本轮踩坑 |
| `fe57e1d` | 序列保存的 DB 级联 + 引擎同步移出 Composable（`PanelsActions.kt`） |
| `9a24945` | 阈值模式暂停跳色 + **只有最大阈值生效**（复核 §2.11 时新发现） |
| `b1dc5c8` | 到点通知文案与实际行为对齐（§2.3） |
| `2064555` | 表盘拖拽量程抽成 `DIAL_MAX_DRAG_MINUTES`（§2.8） |
| `e081691` | `resolve.js` 漏索引顶层 `const val` 导致误报 BROKEN（工具修复） |
| `4c4f375` | 改提醒配置同步运行时（§2.14） |
| `21edf2b` | 首页快速创建的 DDL 补 `locked`（§2.15） |
| `696284c` | `PanelState` 移到 `ui/panels`，消除 `panels`↔`ui` 循环依赖（§2.20） |

### 0.45 一次误判复盘：两条「新建面板」路径（2026-11-29）

> 这一节记录的是**我判断错了的一次调查**，保留下来是因为它比"结论"更有用：
> 「同一个按钮文案对应两条代码路径」这件事本身是个容易踩的坑。

**起初的现象**：走「面板页 → 面板管理 → 新建面板 → 确定」后，面板建出来了，
但**没有示例计时器**，新面板显示「这个面板还没有内容」。当时据此判断为 bug。

**真相**：这个 App 有**两条**「新建面板」路径，行为本来就不同：

| 路径 | 触发条件 | 落库代码 | 是否带示例计时器 |
|---|---|---|---|
| `showNewPanel`（FAB） | **只在面板数为 0 时**可达（`onClick = { if (panels.isEmpty()) showNewPanel = true else … }`） | `PanelsScreen` 里内联 | **是**（"5 分钟" + 一条 `panel_timers`）|
| `showPanelManager`（面板管理 → 新建面板） | 任何时候 | `PanelManagerOverlay.onCreate` | **否**（只建面板） |

我测的是**第二条**，却拿第二条的表现去对照第一条的期望 —— 所以"看不到示例计时器"
是**正确行为**，不是 bug。

**决定性证据**：在第一条路径的内联代码里插日志后，走第二条路径创建面板时
**一条日志都没打印** —— 证明那段代码根本没执行，我一直在看另一条路。

**顺带发现的实际问题**：带示例计时器的那条路径（`showNewPanel`）
**只在面板为空时可达**。用户只要有 1 个面板就永远走不到它 ——
也就是说"新建面板自动放一个 5 分钟示例计时器"这段逻辑，**实际几乎不会被触发**。
这不是 bug，但属于「写了却用不上的功能」，值得产品上确认是否保留。

### 0.5 `PanelsScreen` 的拆分：为什么不能"按注释机械拆"，实际怎么拆的

**原计划**：按文件里的分区注释，把 1741 行的 `PanelsScreen` 机械拆成
外壳 / 序列编辑 / 组编辑 / 拆解合并 / 计时器编辑 5 个文件。

**为什么机械拆不行**：整个 1741 行是**一个** `@Composable fun PanelsScreen(`。
当时实测：

| 区块 | 行数 | 引用的局部变量 |
|---|---|---|
| `Scaffold(...)` 主体 | 519 | **~48** |
| 对话框区（合计） | 692 | 40 |

全函数 69 个局部 `val`/`var`。**抽任何 UI 区块都要传 ~48 个参数或做状态容器** ——
所以"把一段文字剪到另一个文件"这条路走不通。

#### 实际采用的拆法：按职责，而不是按注释位置

| 文件 | 行数 | 职责 |
|---|---|---|
| `PanelsScreen.kt` | 969 | 组合根：状态、各 overlay 的调用点 |
| `PanelsScaffold.kt` | 665 | `Scaffold` 外壳（515 行主体逐字未改）+ `PanelsScaffoldUi` |
| `PanelsActions.kt` | 506 | 纯 `suspend fun`：落库/运行时同步（无 Compose 依赖，可单测）|
| `PanelsGroupDialogs.kt` | 149 | 组编辑、面板管理、重命名、新建面板 |
| `PanelsSequenceDialogs.kt` | 195 | 序列编辑/删除、AI 编译两步、拆解、合并为序列 |
| `PanelsTimerDialogs.kt` | 99 | 计时器编辑/新建、提醒类型、DDL 提前提醒 |

共 **5 个文件，2410 行**（含搬移过程中的注释增补）。

#### 关键经验：按**单个块**量依赖，而不是按整个区域

一开始想整块搬 692 行的对话框区（需要 29 个共享参数）；
改成逐块统计后发现**单个对话框只依赖 1–10 个局部变量**：

| 对话框 | 行数 | 依赖 |
|---|---|---|
| 删除序列确认 | 8 | **1** |
| 重命名面板 | 33 | 4 |
| 新建面板 | 19 | 5 |
| 编辑计时器 | 28 | 5 |
| 提醒类型 | 16 | 7 |
| 新建计时器 | 32 | 7 |
| DDL 提前提醒 | 75 | 8 |

所以能干净搬走。**12 个对话框全部搬完了。**

#### `Scaffold` 外壳最终怎么拆的（2026-11-29）

外壳 515 行引用了 44 个局部变量：**26 个只读快照**（全部来自 `PanelState`）
+ **18 个可变 UI 状态**。没有做「44 个构造参数」，而是：

1. `PanelsScreen` 里那 18 个 `var x by remember { mutableStateOf(..) }` 改成
   `val xState = remember { … }` + `var x by xState` —— 只是把 `MutableState` 暴露出来，
   读写语义完全不变；
2. `PanelsScaffoldUi` 持有 `state: PanelState` + 这 18 个 `MutableState` +
   `modifier` / `toast` / 2 个 `suspend` 局部函数（`deleteTimerRows`、`archiveAndEndTimer`）；
3. `PanelsScaffold` 内部先逐字重建 26 个只读别名（`val panels = state.panels` 等），
   再 `var x by ui.x` 重新委托 18 个可变状态，然后**原样粘贴 515 行主体**。

好处：**没有改一行渲染逻辑**，编译通过即等价；搬迁风险被压到最低。
代价：主体里两处 `dependencies` 回调的命名参数（函数类型不支持命名实参）
改成了位置实参，以及 `removeRefPanelId =` 这种写法要跟着改。

#### 剩下什么

`PanelsScreen` 969 行里是**状态区**（`remember` / Flow 收集 / 回调定义）+
各 overlay 的调用点。它已经是一个「组合根」该有的样子：只接线，不渲染细节。

若还要进一步，唯一的下一步是把状态区搬进 `PanelsUiState` 类（真正意义上的
状态容器），但那属于**新的设计**而不是拆分，且需要逐屏验证。

#### 教训

- **不要拿"整块"的行数/依赖数去判断可拆性**，要**逐块**量。
  整块统计会得出"不可拆"的错误结论（29 个共享参数），
  逐块统计才发现每块只有 1–10 个依赖。
- 依赖数少的块先搬；`Scaffold` 这种 48 依赖的留到最后，
  等前面的块搬完，它的依赖清单才看得清。

---

## 1. 现状架构图（实际依赖方向，不是 README 里的愿景）

### 1.1 包与规模（2026-11-29 实测）

```
ext/                                     24,321 行 / 97 个 .kt
├── ExtApplication.kt                      933   ← 唯一的"编排层"，仍混多种职责（§3.1）
├── ui/                                 14,224   12 个子包，占全仓 58%
│   └── panels/  PanelsScreen 1741（单函数）/ TimerCells 481 / SequenceCell 474 / PanelDialogs 458 …
├── domain/                              2,596   PanelRunner 581 / StepSequenceEngine 381 /
│                                                DialFractions / OverlayPolicy / KeepAlive / ArchiveRules …
├── service/                             1,907   3 个前台服务 + KeepAlive + 2 Receiver + 自绘 View
│                                                + ForegroundServiceSupport（本轮新增）
├── data/                                1,194   Room 实体 + DAO + 全部迁移（version 11）
├── llm/                                 1,149   HttpURLConnection 客户端 + 路由 + 提示词 + JSON 解析
├── io/                                    704   BackupFormat（DTO/ref）+ BackupManager（SAF）
├── settings/SettingsRepo.kt               485   DataStore，23 个设置项
├── alarm/                                 461   振动 / 闪屏 / 手电筒 / 耳机声
└── panels/PanelState.kt                   318   **已接线**（原报告说是死代码，现已修）
```

测试：`app/src/test` **25 个文件 / 290 个 `@Test` / 4,478 行**。

### 1.2 实际依赖图

```
                     ┌───────────────────────────┐
                     │       ui/  (12 个子包)      │
                     └───────────────────────────┘
     85 处 DAO 直调 │  ~110 处 settings 直读 │            │
          │                     │             │            │
          ▼                     ▼             ▼            ▼
     ┌────────┐          ┌─────────┐    ┌────────┐   ┌──────────┐
     │ data/  │          │settings/│    │ service/│   │  alarm/  │
     └────────┘          └─────────┘    └────────┘   └──────────┘
          ▲                                  │  ▲          ▲
          │                                  │  │读 App 上   │
          │                                  │  │的 3 个缓存 │
     ┌────┴────────┐                         │  │          │
     │  domain/    │                         ▼  │          │
     │ (纯 Kotlin)  │◄───────────────┌────────────┴──┐     │
     └─────────────┘                │ ExtApplication │─────┘
                                    │    (567 行)    │
                                    └────────────────┘
```

### 1.3 这张图里最重要的三条事实

1. **`ui/` 是事实上的"应用层"**：既是表现层，又是用例层。UI 里直接调 DAO **85 处**
   （`PanelsScreen` 65 / `SequencesScreen` 12 / `HomeScreen` 6 / `AlertsScreen` 2）。
2. **`domain/` 是唯一分层成立的地方**：三个文件只依赖 `data/` 的实体，不碰 Android、不碰 Compose。
   65 个单测全在它身上 —— 这是全工程唯一"可验证"的部分。
3. **`service/` 没有自己的状态**，靠读 `ExtApplication` 上的 3 个 `@Volatile` 缓存
   （`seqOverlayInfo` / `flashIntervalMillis` / `database`）工作，缓存维护逻辑全写在 Application 里。

### 1.4 `ui/panels/PanelState.kt` 是一块没有接上的死代码

`rememberPanelState()` 全工程**零调用**（grep 只命中自身声明 `PanelState.kt:42`）。
它的内容**逐行复制**在 `PanelsScreen` 里：

| 逻辑 | PanelState.kt（死） | PanelsScreen.kt（活跃） |
|---|---|---|
| 面板订阅 | `:49-50` | `:119-124` |
| 当前面板计时器 | `:56-58` | `:128` |
| allTimers / allRefs | `:60-63` | `:239-242` |
| groups / allGroupMembers | `:65-69` | `:244-248` |
| 设置项 5 连 | `:81-85` | `:111-117` |
| gridEntries | `:222-236` | `:282-296` |
| persistOrder | `:239-261` | `:344-364` |
| runningCountByPanel | `:127-137` | `:389-399` |
| stepsBySequence | `:117-124` | `:369-376` |

**后果**：AGENTS.md 把"数据订阅已抽到 PanelState.kt"记为已完成项，它其实是**没接上的副本**。
以后谁去改 `PanelState.kt` 都不会有可见效果，而两份会持续漂移。
这是"看起来重构过、其实没重构"的典型形态，比不做更危险。

---

## 2. 设计逻辑问题清单

> 格式：**问题 → 证据 → 后果 → 建议**。⚠️ = 用户可感知的行为错误；📐 = 一致性/可维护性；🧹 = 死代码。

### ⚠️ 2.1 提前提醒（DDL lead reminder）全链路是死的

**证据**

1. 建 DDL 时写库并塞给运行时：`PanelsScreen.kt:1289-1296`（`clearTimer` + `upsertAll`）、
   `:1298`（`runner.setLeadMinutes`）、`:1303`（`markLeadsBaseline`）。
2. `PanelRunner` 能力齐全：`PanelRunner.kt:96` `leadMinutesOf`、`:98` `setLeadMinutes`、
   `:255-261` tick 里发 `_leadAlerts`。
3. `ExtApplication` 订阅了它并弹通知 + 震动 + 声音：`ExtApplication.kt:363-369`。
4. **但是**：
   - `setLeadMinutes` 全工程只有 `PanelsScreen.kt:1300` 一处调用；
   - 冷启动时 `leadMinutesOf` 永远是空 map，**没有任何代码从 `deadline_reminders` 表读回档位**
     （`deadlineReminderDao().forTimer` 与 `.pending()` 在 `AppDatabase.kt:175` / `:178`
     定义后**零调用**）；
   - `markFired()`（`AppDatabase.kt:191`）也**零调用**，`fired` 列永远是 `false`；
   - 带提前提醒创建 DDL 的唯一入口 `PendingDeadline`（`PanelsScreen.kt:1345-1349`）
     只能通过 `showDeadline` 打开（`:1217`），而 `showDeadline` 置 true **全工程零处**；
   - `TimerEditDialog` 的"截止时刻"模式（`PanelDialogs.kt:247-270`、`:296`）返回的
     `deadlineEpoch` 在新建分支里**只用于 `startUntil`、从不落库**（`PanelsScreen.kt:1172-1193`、`:1269-1275`）。

**后果**：一个功能从 UI 到 DB 到运行时每层都写了，但两端没接上。用户要么进不去（无入口），
要么重启后提醒静默消失。更糟的是 `deadline_reminders` 一直被导出进备份
（`io/BackupManager.kt:105`、`:204-213`），制造"功能在正常工作"的错觉。

**建议**（2 次提交）：

1. `PanelRunner` 增加 `fun attachLeads(timerId: Long, leads: List<Long>)`，由**调用方**
   从 `deadlineReminderDao().forTimer()` 读出后交进来（domain 不碰 DAO）。
2. `ExtApplication.onCreate` 增加 `restoreDeadlines()`：查
   `kind='Deadline' AND deadlineEpochMillis > now` 的计时器重建 `TimerRuntime` 并 `attachLeads`。
   这一步同时修掉 §2.21 的冷启动问题。
3. 给 `showDeadline` 一个入口（面板长按菜单加一项），**或**删掉 `DeadlineDialog` + `PendingDeadline`
   整条路径，让 `TimerEditDialog` 成为唯一 DDL 入口（§2.15 的重复也一并消失）。

---

### ⚠️ 2.2 警报配置选了也不生效：`AlertProfile` 只用了 1/4 个字段

**证据**

- 到点震动**确实**从 profile 取波形：`ExtApplication.kt:426-435` ✅
- 提前提醒的震动**硬编码**：`ExtApplication.kt:366` `longArrayOf(0L, 300L, 150L, 300L)`
- `screenFlash` 可在 UI 修改（`AlertsScreen.kt:134-141`），但到点闪烁**不看它**：
  应用内只看 `alerting` 集合非空（`ScreenFlashOverlay.kt:61-79`），
  后台只看 `canDrawOverlays`（`AlertOverlayService.kt:67`）。
- `torchFlash` 可在 UI 修改（`AlertsScreen.kt:152-159`），但 `TorchAlerter.start()`
  只在 `AlertDispatcher` 里被调（`alarm/AlertDispatcher.kt:54`），
   而 `AlertDispatcher` **只在警报页预览时被 new**（`AlertsScreen.kt:85-86`）。
- `soundEnabled` 同上，且 `AlertDispatcher.kt:56-57` 明写"本版本不实现音频播放"。

**后果**：用户在警报页拨了「屏幕闪烁 开/关」「手电筒 开/关」，**到点毫无反应**。
典型的"UI 承诺了、实现没兑现"。

**建议**：把 `ExtApplication.observeAlerts()`（`ExtApplication.kt:330-413`）里的三处
换成应用级的 `AlertDispatcher` 实例（拆成 `AppAlertDispatcher(context, scope)`，
闪屏复用 `ScreenFlashOverlay` 的 `alerting` 流、手电筒直接 `TorchAlerter.start`）。
**更保守的替代**：先把 `AlertsScreen.kt:134-160` 两个 Switch 删掉——别留改了没效果的开关。

---

### ⚠️ 2.3 「已读」粒度与通知不一致：通知点了不停提醒

**证据**

- `PanelRunner.acknowledge(id)` 是按 id 的（`PanelRunner.kt:124-126`）✅
- 到点通知在 `rt.timerId` 上（`ExtApplication.kt:478`），但它的 `PendingIntent`
  只是 `getLaunchIntentForPackage`（`ExtApplication.kt:453`）—— **打开 App 不等于 acknowledge**。
- 唯一会停提醒的路径是用户去点计时器卡片（`PanelsScreen.kt:685-698` 走 `stop`/`resume`/`start`）。
- `clearAll()` 是**全清**（`PanelRunner.kt:329-332`），任何批量操作都可能顺带清掉其他计时器的提醒。

**后果**：A、B 同时到点，用户从通知进 App 处理了 A，B 的通知还在，
但震动是否恢复取决于上一次 `startLoopingVibration` 的循环还在不在跑
（`ExtApplication.kt:372-380` 只在集合内容变化时启停）—— 行为不确定。

**建议**：给 `TimerRuntime` 加 `acknowledged: Boolean`；
通知的 `PendingIntent` 改成指向一个 `BroadcastReceiver`，收到即 `acknowledge(timerId)`；
Application 侧改成"`alerting` 里存在 `!acknowledged` 的条目才震动"。一处改动修一类问题。

---

### ⚠️ 2.4 计时器改名在从列表编辑时会把运行时整条清掉

**证据**

- `PanelRunner.updateLabel()`（`PanelRunner.kt:300-304`）只被 `PanelsScreen.kt:581` 调用（全屏改名）。
- 列表模式单击 → `TimerEditDialog` → `db.timerDao().upsert(...)`（`PanelsScreen.kt:1138-1155`）
  → 然后 `runner.clear(editingTimer.id)`（`:1158`），**运行时整条删除**。

**后果**：计时器**正在跑**时从列表改名，`clear()` 丢掉运行时状态（`PanelRunner.kt:324-327`），
倒计时归零，正在响的提醒也会被 acknowledge。用户视角是"只改了个名字，计时器被重置了"。

**建议**：`:1158` 改成按情况分支——
运行时不存在 → 什么都不用做；时长没变 → `runner.updateLabel()`；时长真变了 → 才 `clear()`。
前提是把"改名"和"改时长"拆成两个不同的 `onConfirm` 语义。

---

### ⚠️ 2.5 同一个「已过期」语义有 3 个判据，全屏和卡片给出相反结论

**证据**

| 判据 | 定义 | 位置 |
|---|---|---|
| `expired` | `overdueMillis > 0 \|\| (remaining <= 0 && total > 0)` | `PanelRunner.kt:42-43` |
| `isOverdue` | `expired && running` | `PanelRunner.kt:52` |
| 全屏中央控件 | `runtime?.isOverdue == true` | `TimerFocusScreen.kt:93` |
| 卡片状态行 | `(runtime?.overdueMillis ?: 0L) > 0L` | `TimerCells.kt:140`、`:147` |
| 卡片"重置"按钮 | `!running \|\| runtime.isOverdue` | `TimerCells.kt:154` |
| 全屏按钮 | `if (running) onPause else onStart` | `TimerFocusScreen.kt:276` |
| 盘面颜色 | `overdueMillis > 0` | `WheelTimerView.kt:106` |

AGENTS.md 专门写了一节"必须用 `isOverdue` 不能用 `expired`"，但 6 个调用点用了 3 种判据。

**两个可复现的后果**

1. **已超时 → 暂停 → 进全屏**：中央控件显示"暂停"（`TimerFocusScreen.kt:116` 的 `showInner`
   用的是 `isOverdue = false`），而卡片状态行仍显示"超时 03:12"（`TimerCells.kt:140`）。
2. **暂停 → 全屏点中央按钮**（`TimerFocusScreen.kt:235-241`）：`overdue=false`、`running=false`
   → 走 `onStart()` → `PanelsScreen.kt:551-565` 判断 `cur != null && !cur.running && !cur.expired`
   → `expired` 为 true 使条件不成立 → 落到 `else`：`runner.clear(); runner.start()` = **重置**。
   这正是 AGENTS.md 说已修好的 bug，在**全屏中央按钮**这条路径上又回来了；
   网格上的同一操作走 `PanelsScreen.kt:693-698`（`running → stop`，`else → resume`），**逻辑不同**。

**建议**：把点击语义收敛为 `PanelRunner` 上唯一方法
`fun tap(timer: TimerItem): TapResult`，`TimerCells` / `TimerFocusScreen` /
`DraggableGrid.onClick` / 悬浮窗按钮全调它。这是本报告**收益/风险比最高**的一条：
纯 Kotlin、可直接用 `StepSequenceEngineTest.kt:54` 那套 `runTest` 写法加单测。

---

### ⚠️ 2.6 列表模式"删除"只解除面板关联，不删计时器，文案却说"已删除"

**证据**

- 卡片删除 `PanelsScreen.kt:757-772`：`runner.clear` + `panelDao().removeRef`，**无 `deleteById`**。
- 列表批量删除 `PanelsScreen.kt:610-624`：同样只 `removeRef`，然后 `toast("已删除 $n 个计时器")`。
- 对照：拆解流程**已经改对了**——`PanelsScreen.kt:999-1000` 明确加了 `deleteById`，
  且注释写着"只 removeRef 会留下孤儿行"。

**后果**：删掉的计时器仍在库里，于是
(1) 被 `BackupManager.buildBackup()` 全量导出（`BackupManager.kt:72`）；
(2) 出现在面板编辑器的添加列表里（无 `deleteById` 的那批仍为 `allTimers`）；
(3) 批量删除**没有确认框**。

**建议**：抽 `PanelActions.deleteTimer(panelId, timerId)`，内部固定
`runner.clear → removeRef → deleteById`，卡片与列表两处都走它，并补确认框。

---

### ⚠️ 2.7 「组」功能：代码 300+ 行，实际入口几乎不可达

**证据**

- `gridEntries` 包含 `EntryKind.Group`（`PanelsScreen.kt:282-296`、`PanelState.kt:224-236`）。
- 建组唯一入口 `onCreateGroup`（`PanelsScreen.kt:1044`）挂在 `PanelEditorDialog` 上，
  而该按钮要求**选中 ≥2 个计时器**（`PanelEditorDialog.kt:289` `selected.size >= 2`）；
  `PanelEditorDialog` 本身只能从 `PanelManagerDialog.onEdit`（`PanelsScreen.kt:847`）进入，
  这条路径**不携带任何计时器选中状态**。

**后果**：`groups` 实际恒为空，`TimerGroupCell.kt`（152 行）与组相关分支是"理论可达、实际不可达"。
同时它给 `backup`、`MIGRATION_2_3`、两个 DAO 带来持续维护负担。

**建议**：先确认功能取舍。不做 → 删 `EntryKind.Group` 分支（`PanelsScreen.kt:737-751`）、
`TimerGroupCell.kt`、UI 侧 `groupDao` 调用（迁移不能删，保留）。要做 → 在面板管理里补一个明确入口。

---

### 📐 2.8 时长上限三套口径，且 DDL 可以超过盘面量程

**证据**

- 盘面 `PieTimerView(maxMinutes = 60)`（`WheelTimerView.kt:60`、`:100`），
  **5 个调用点全部硬编码 60**（`TimerCells.kt:113`、`:329`、`TimerGroupCell.kt:106`、
  `PanelDialogs.kt:233`、`TimerFocusScreen.kt:209`）。
- `DurationSlider` 是 10 秒 .. **6 小时**（`DurationSlider.kt:43-44`）。
- `HmsWheelPicker` 无上限。
- `HomeScreen.createTimer()` 把"目标时刻 − 现在"直接写库（`HomeScreen.kt:138-145`、`:245`）。

**后果**

1. 首页建 8 小时计时器 → 盘面 `progress` 起始就是 1.0，但刻度只画 60 分钟
   （`WheelTimerView.kt:238`），看起来"一直满格不动"。
2. `ColorMode.Interval` 的桶数是 `totalMillis / intervalMinutes`（`WheelTimerView.kt:447-452`），
   8 小时按 5 分钟一档 = 96 桶，`trafficStepColor` 给出 96 个几乎一样的颜色 —— **等间隔模式对长时长失效**，
   与 AGENTS.md「三种模式全部走同一条红绿灯色带」的承诺不符（色带只有 3 个锚点，96 桶是退化的）。
3. `TimerFocusScreen` 拖动改时长时 `maxMillis = 1 小时`（`WheelTimerView.kt:99-100` +
   `TimerFocusScreen.kt:210`），3 小时的计时器在全屏视图里**根本无法用拖动调整**。

**建议**：新建 `domain/DurationRange.kt`（纯 Kotlin，可单测）：
```kotlin
object DurationRange {
    const val MIN = 10_000L
    const val MAX = 6 * 3_600_000L
    fun dialMinutesFor(totalMillis: Long): Int =
        if (totalMillis <= 3_600_000L) 60 else ((totalMillis / 3_600_000L) + 1).toInt() * 60
}
```
5 个调用点改传 `DurationRange.dialMinutesFor(total)`。一处改动、五个调用点受益。

---

### 📐 2.9 任务点名的 `fractionDivisions` 已修好；真正还漂的是「阈值色阶」

**先说结论**：`fractionDivisions` 的三处范围**已经统一**，这点必须写清楚，避免误伤：

- 唯一定义 `SettingsRepo.kt:441-443`（`MIN=2 / MAX=12 / DEFAULT=4`）
- 读夹取 `:176-178`、写夹取 `:337`
- 滚轮值域由常量生成 `SettingsScreen.kt:73-75`
- 盘面取色 `WheelTimerView.kt:461-464`、色带预览 `NumberWheel.kt:250-253`

残留小问题：UI 首帧默认值仍写死 `4`（`SettingsScreen.kt:94`、`PanelsScreen.kt:116`、
`PanelState.kt:84`、`WheelTimerView.kt:76`），与 `DEFAULT_FRACTION_DIVISIONS` 无引用关系。

**真正还在各写一套的是「变色阈值的颜色阶」**：

| 环节 | 取值 | 位置 |
|---|---|---|
| 解析时夹取 | `p.coerceIn(0, 3)` | `SettingsRepo.kt:452` |
| 文档语义（注释） | 0=主色 1=琥珀 2=橙 3=红 | `SettingsRepo.kt:55` |
| 设置页色点 | **`ExtColors.Palette[idx]`**（8 色调色板） | `SettingsScreen.kt:222` |
| 面板把阈值传给盘面 | **`ExtColors.Palette[idx]`**（同样 8 色） | `PanelsScreen.kt:340-344`、`PanelState.kt:111-115` |
| 新阈值档位分配 | `thresholds.size.coerceIn(0, 3)`，**不校验重复** | `SettingsScreen.kt:472-473`、`SettingsRepo.kt:318-324` |
| 盘面实际取色 | 按"剩余落到第 i 档就用第 i 个颜色" | `WheelTimerView.kt:483-507` |

**后果**：默认值 `DEFAULT_THRESHOLDS = "60:0,10:1,3:2,1:3"`（`SettingsRepo.kt:432`）在设置页画成
**绿 / 黄绿 / 黄 / 橙**（Palette 前 4 个），而设计意图是 **绿 / 琥珀 / 橙 / 红**。
于是设置页色点与盘面颜色**不是同一套**——正是 AGENTS.md 在 `PaletteStrip` 注释里
（`NumberWheel.kt:233-237`）说已经修过的那个问题，但**只修了 Fraction 模式，Threshold 模式没修**。

**建议**：`ColorThreshold.paletteIndex` 改名 `colorStep`，取值改为 `0..(TrafficAnchors.size-1)`，
新增 `const val THRESHOLD_COLOR_STEPS`，设置页色点与盘面**都走 `ExtColors.trafficStepColor`**。
新增阈值时按"当前档位 +1 mod STEPS"分配，保证不重复。

---

### 📐 2.10 时长/时刻格式化 6 个实现，其中 2 个逐字相同

脚本比对（去注释 + 去空白后逐字比较顶层函数体）唯一命中的一组：

```
ui/panels/TimerFocusScreen.kt:49   fun clockOf(epochMillis: Long)
ui/sequences/SequenceRunnerScreen.kt:182  fun clockOf(epochMillis: Long)   ← 逐字相同
```

其余：

| 语义 | 实现 | 位置 |
|---|---|---|
| `HH:mm` | **3 份** | `ui/common/Formatters.kt:6`、`TimerFocusScreen.kt:49`、`SequenceRunnerScreen.kt:182` |
| 倒计时 `1h23m` | `formatRemaining` | `DeadlineCalculator.kt:91-102` |
| 大号 `1:23:45` | `formatBig` | `WheelTimerView.kt:386-393` |
| 合计 `2h10m` | `formatTotalDuration` | `SequenceDuration.kt:51-60` |
| `MM:SS` | `formatMmSs` | `SequenceOverlayService.kt:344-348` |
| `X分Y秒` | **2 份** | `SequenceOverlayService.kt:339-342`、`SequenceRunnerScreen.kt:176-179` |

`SequenceOverlayService.kt:344` 的注释本身就是诊断结论：
"照 SequenceRunnerScreen 的写法，不跨包引用 UI 层的 private 函数"——
**因为函数是 private 的，所以只能抄一份**。这是分层没做对之后的应对方式。

**建议**：`ui/common/Formatters.kt` 升级为 `util/TimeFormat.kt`（只依赖 `java.util`，无 Android 依赖），
6 个实现收进去，`service/` 与 `ui/` 共用。净删约 40 行。

---

### 📐 2.11 阈值模式下暂停仍会变色（AGENTS.md 承诺的不跳变只对两种模式成立）

**证据**

- `pickColor()` 顶层守卫：`if (!running && frac >= 0.999f) return ExtColors.TrafficStart`（`WheelTimerView.kt:433`）。
- `Threshold` 无配置走 `trafficColor(frac)`（`:439`）✅；
  **有配置**走 `colorForRemaining()`，而它第一行是 `if (!running) return ExtColors.Primary`（`:489`）。

**后果**：阈值模式有配置时，暂停一个跑到一半（橙色）的计时器，颜色跳回主色蓝。
这正是 AGENTS.md 说"用户明确要求不要"的现象。

**建议**：删掉 `colorForRemaining` 第 489 行那一句，把"未运行不跳色"的守卫留在 `pickColor` 顶层一处。

---

### 📐 2.12 序列暂停：引擎有完整实现和注释、卡片有状态展示、UI 没有入口

**证据**

- `StepSequenceEngine.pause()` / `resume()` 实现完整（`StepSequenceEngine.kt:129-151`），
  注释里复盘过一次"空转卡死"事故。
- `Phase.Running.paused` 被卡片使用（`SequenceCell.kt:278-279`、`:287`）。
- 但 `SequenceFocusScreen` 只有"开始 / 下一阶段 / 停止 / 重置"（`SequenceFocusScreen.kt:154-161`），
  `grep '\.pause\(\)' / '\.resume\(\)'` 在 `ui/` **零命中**。
- `StepSequenceEngineTest` 15 个用例里**没有一个**覆盖 pause/resume。

**后果**：`SequenceCell` 会显示"· 已暂停"，但**没有任何路径能进入它**。

**建议**：补 UI（收益大、不改引擎）：`SequenceFocusScreen` 的 `isActive` 分支加「暂停 / 继续」，
并在 `StepSequenceEngineTest` 补 2 个用例（暂停不扣时间、恢复接着扣）。

---

### 📐 2.13 三个设置项"存得有、读得没有"

| 设置 | 定义 | 写入 | 有效读取 | 结论 |
|---|---|---|---|---|
| `ringtoneUri` | `SettingsRepo.kt:185` | `AlertsScreen.kt:245`、`:338` | **无**：`ExtApplication.kt:141-142` 从不设置它 | 🧹 用户选的铃声永不生效 |
| `soundEnabled` | `SettingsRepo.kt:188` | `AlertsScreen.kt:276` | **无**：`HeadphoneSoundAlerter.kt:60` 不看它 | 🧹 关了总开关到点仍会响 |
| `backgroundEnabled` | `SettingsRepo.kt:197` | `SettingsScreen.kt:324` | **无**（只在 `SettingsScreen.kt:99`、`:320`） | 🧹 开关无任何效果 |

**建议**：`ringtoneUri` 与 `soundEnabled` 照 `ExtApplication.observeFlashSetting()`（`:176-180`）
的写法接上（约 8 行）。`backgroundEnabled` 建议**删开关**——它的语义与 `PanelRunner` 常驻设计矛盾。

---

### 📐 2.14 改提醒配置后，正在跑的计时器仍用旧配置

- `TimerRuntime.alertProfileId` 只在 `start` / `startStopwatch` / `startUntil` 时从实体复制
  （`PanelRunner.kt:170`、`:190`、`:223`）。
- 用户改配置：`PanelsScreen.kt:1116` `upsert(alertProfileId = pid)`，**没有对应的运行时同步方法**
  （`PanelRunner` 上根本没有 `updateAlertProfile`）。
- 对照 `PanelRunner.updateLabel` 的注释（`:291-299`），它精确描述了同一个坑，**但只对 label 做了同步**。

**建议**：照 `updateLabel` 加 `updateAlertProfile(timerId, profileId)`（6 行），在 `:1116` 之后调用。

---

### 📐 2.15 同一"计时器"两条创建路径，字段规则不同

| | 面板里新建 | 首页快捷建 |
|---|---|---|
| 代码 | `PanelsScreen.kt:1127-1160` / `:1166-1195` | `HomeScreen.kt:228-256` |
| `kind` | 固定 `Countdown`（即使选了截止时刻） | 按按钮传 |
| `deadlineEpochMillis` | **不写**（只拿去 `startUntil`） | 写入 |
| `locked` | 不写（默认 false） | 即 DDL **也不写**（默认 false） |
| 落哪个面板 | 当前面板 | **第一个面板** |

**后果**：
1. 面板里选"截止时刻"建的计时器**不是 DDL**（`kind = Countdown`、`deadlineEpoch = null`），
   重启后只是"剩余 8 小时"的普通倒计时，**与实际截止时刻脱钩**，用户以为建了 DDL。
2. 首页建的 DDL `locked = false`，靠 `isEditable` 的 `kind != Deadline` 兜住
   （`TimerItem.kt:47-48`），但 `locked` 列从此有了第三种语义，与 `MIGRATION_6_7`
   的回填规则（`AppDatabase.kt:305`）不一致。

**建议**：合并到 `PanelActions.createTimer(...)`，三个字段的规则只写一次：
```
kind   = if (deadlineEpoch != null) Deadline else Countdown
locked = kind == Deadline
duration = if (deadlineEpoch != null) deadlineEpoch - now else 用户时长
```

---

### 📐 2.16 `locked` 的回填在写回路径上被抹掉

`TimerItem.isEditable` 的双保险设计是对的（`TimerItem.kt:35-48`），这条经验值得保留。但仍有第三种写法：

- `PanelsScreen.kt:1152`：`locked = keepDeadline && editingTimer.locked` —— **直接读 `locked` 再写回**。
- `PanelsScreen.kt:1256`：`commitDeadline` 里硬编码 `locked = true`。

**后果**：一条 `locked = false` 的老 DDL（v6 前数据 / 备份导入数据）被编辑保存后 `locked` 仍是 `false`，
正是 `MIGRATION_6_7`（`AppDatabase.kt:299-307`）刚花力气回填、`isEditable` 注释
（`TimerItem.kt:38-40`）刚警告过的那类"静默退回"。

**建议**：`:1152` 改成 `locked = keepDeadline`（DDL 一律锁）；
或给 `TimerItem` 加 `fun withLockRule() = copy(locked = kind == Deadline)`，所有 upsert 前过一遍。

---

### 📐 2.17 `timeoutAutoAdvance` 是死字段，且与产品要求冲突

- 字段：`StepSequence.kt:59-60`；备份 DTO 也带着它（`BackupFormat.kt:86`、`:222`）。
- 引擎**完全不读**（`StepSequenceEngine.kt` 全文无 `autoAdvance`）。
- 文档明确要求"超时**不会自动跳步**，必须用户点击"（`StepSequenceEngine.kt:30-31`）。

**建议**：从备份 DTO 里删掉（`ignoreUnknownKeys = true` 保证旧文件仍能导入）；
实体字段保留但标 `@Deprecated` 并注明"永远 false"（Room 不支持删列）。

---

### 📐 2.18 删除一律"父删子留"，孤儿行会进备份并让计时器凭空消失

| 删除动作 | 级联情况 | 位置 |
|---|---|---|
| 删面板 | **不删** `panel_timers` / `timer_groups` / `group_members`，不置空 `sequences.panelId` | `PanelsScreen.kt:863`、`:1036-1041` |
| 删序列 | 删 steps ✅ | `PanelsScreen.kt:312-333`、`SequencesScreen.kt:166-186` |
| 删组 | 删 members ✅ | `PanelsScreen.kt:1065-1071` |
| 删计时器 | **不删** `deadline_reminders` / `group_members` | §2.6 |
| 替换式导入 `wipeAll` | 删 6 类，**漏 `panel_timers`** | `BackupManager.kt:229-244` |

Room 里**没有任何 `@ForeignKey`**（`AppDatabase.kt:194-209`）——这是有意选择（避免清库时约束爆炸），
代价是每条删除路径都必须手工级联，**目前只有 2/5 条做到了**。

**最具体的后果**：删面板残留的 `timer_groups.panelId` 指向不存在的面板 →
`observeGroups(panelId)` 查不到，但 `allGroupMembers` 仍返回这些成员（`PanelsScreen.kt:247`）→
`groupedTimerIds` 把它们排除在网格外（`:292` `timers.filter { it.id !in groupedTimerIds }`）
→ **计时器凭空消失**。

**建议**：新建 `data/CascadeDelete.kt`（4 个纯函数），按
`面板 → (refs, groups, group_members, sequences.panelId) → 计时器 → (reminders)` 顺序写死；
7 条删除入口全调它。同时给 `wipeAll` 补 `panel_timers`（`observeAllRefs()` 已存在，`AppDatabase.kt:58`）。
**单次改动约 60 行，消灭 5 个缺口。**

---

### 📐 2.19 Room 迁移链逐条核对 + 一处更隐蔽的降级清库风险

| 迁移 | 内容 | 风险 |
|---|---|---|
| 1→2 | `timers` + `kind DEFAULT 'Countdown'`、`+ deadlineEpochMillis` | 可接受（老数据本就看不出 DDL） |
| 2→3 | 建 `timer_groups` / `group_members` | 纯加法 ✅ |
| 3→4 | `sequences` + `panelId` | 纯加法，老序列 `panelId = NULL`（不在任何面板里）✅ |
| 4→5 | 建 `deadline_reminders` | 纯加法 ✅ |
| 5→6 | `timers` + `locked DEFAULT 0` | ❌ **老 DDL 全成可编辑**（已在 6→7 回填） |
| 6→7 | `steps` + `difficulty` / `context`；`UPDATE timers SET locked=1 WHERE kind='Deadline' AND locked=0` | ⚠️ 回填规则与写回路径不一致（§2.16） |

**关于 `fallbackToDestructiveMigrationOnDowngrade()`**（`AppDatabase.kt:329`）：
注释（`:319-320`）说"仅在降级安装时允许破坏性回退，属于用户主动行为"。
但 CI 产物分发（AGENTS.md 描述的装机流程）里回滚旧 APK 很常见，而它**静默删库**——
这正是 AGENTS.md 已知问题 #1 描述的坏行为，只是触发条件缩小了。
`ExtApplication.kt:502-509` 那段精心写的"迁移失败提示"**接不住它**（它不抛异常，它删表）。

**建议**：删掉这一行（1 行）。降级时 Room 抛异常 → 被 `ExtApplication.kt:502-509` 捕获 →
弹"数据库打不开，请先备份再反馈"——**同一份代码已经设计好这个交互，白用不用。**

**另：`vibrationRepeatIndex` 也是死字段**——`AlertProfile.vibrationRepeatIndex`（`AlertProfile.kt:22`）
默认 `-1`、播种时也写 `-1`（`ExtApplication.kt:516`），但 `AlertDispatcher.kt:47` 在 `loop=true` 时
强制成 `0`，而真正在用的 `ExtApplication.startLoopingVibration` **完全忽略它**、硬编码
`repeatIndex = 0`（`ExtApplication.kt:435`）。字段存在、有默认值、有 UI 语义，实际永远被当成"无限循环"。

---

### 📐 2.20 跨层循环依赖：`panels/` 依赖 `ui/`，而它本该是被 `ui/` 使用的层

```
panels/PanelState.kt:27   import ...ui.ExtColors          ← 全局可变单例
panels/PanelState.kt:28   import ...ui.panels.EntryKind   ← UI 类型
panels/PanelState.kt:29   import ...ui.panels.PanelEntry  ← UI 类型
            ↓
ui/panels/  （PanelEntry 与 ExtColors 的定义处）
```

`panels` 包只有一个文件，它不是"从 UI 抽出的状态层"，而是**依赖 UI 类型、且没被使用的副本**。
即使把它接上，它也不可能是"逻辑层"——AGENTS.md 明确说 `ExtColors` 不要在 Composable 之外长期缓存。

**建议**：**删除 `panels/PanelState.kt`**（-262 行）。
要抽状态，正确边界是 `panels/PanelActions.kt`：只依赖 `data/` + `domain/` + `settings/`，
暴露 `suspend fun`，不碰任何 Compose 类型（见 §3.3）。

---

### 📐 2.21 计时器运行时在进程重启后全部丢失（"序列状态未持久化"的同类问题）

- `PanelRunner._runtimes` 是纯内存 `MutableStateFlow`（`PanelRunner.kt:67`），
  没有任何持久化，`ExtApplication.onCreate` 也不做恢复（`ExtApplication.kt:165-174`）。
- `BootReceiver` 是空实现 + `// TODO`（`BootReceiver.kt:16`），且**即使实现了也帮不上**：
  它只处理 `ACTION_BOOT_COMPLETED`（`:15`），杀进程再打开时不会触发。
- README「已知限制」只写了"**序列**状态未持久化"，但**普通计时器和 DDL 同样不持久化**。

**后果**：进程被杀（低内存、强制停止、系统回收）后，所有正在跑的计时器与 DDL 一起消失；
一个"差 2 小时到期"的 DDL 从此不再提醒。这是这类 App 用户最难原谅的一类问题。

**建议**：与 §2.1 合并做——`ExtApplication.onCreate` 里加 `restoreRuntimes()`：
查所有 `kind='Deadline'` 且 `deadlineEpochMillis > now` 的，重建为 DDL 运行时；
普通倒计时按 README 的既定取舍**可以不恢复**，但**DDL 必须恢复**（它的语义是绝对的）。
`BootReceiver` 可以保持"什么都不做"，只要它不做假动作。

---

### 📐 2.22 既有约定"新增代码要记日志"没落实，而检查脚本看不见自己

- `runCatching` 共 **64** 处（AGENTS.md 写的是 50 处，实际更多）；`logCatching*` 只有 **9** 处，**全在 `ExtApplication.kt`**。
- `ui/` 里 **0 处** `logCatching`，`PanelsScreen.kt:373`、`:393` 仍是裸 `runCatching`。
- `tools/unused2.js` 第 15 行是 `if (unused.length > 1) console.log(...)` ——
  **"只有一个未使用 import"的文件永远静默通过**。实测漏报 1 处：
  `ui/sequences/SequencesScreen.kt:45`（`StepSequenceEngine` 真未使用）。
  (`resolve.js` 报的 `PanelsScreen.kt:55` `ConfirmDeleteDialog` 是**误报**，`:1097` 确实在用，
  说明该脚本的匹配规则本身也不精确。)

**建议**：`unused2.js` 的 `> 1` 改成 `> 0`（1 行），再补误报规则。
**会撒谎的检查比没有检查更危险**——AGENTS.md 要求"推送前三项全绿"，而其中一项漏报的恰好是它自己声称在管的东西。

### 📐 2.23 文档与代码漂移

见 §0 表格，另加 `AGENTS.md:100-101` 的 Room 版本（写 6、实际 7）与
`AGENTS.md:28` 的"无单元测试"（实际 65 个 `@Test`）。这两条直接改变接手者的判断。

---

## 3. 模块化问题清单

### 3.1 🔴 `ExtApplication` 承担 5 种职责（567 行）

| 职责 | 行号 | 该属于 |
|---|---|---|
| (a) 依赖容器（DB / Settings / Runner / Engine 的 lazy） | `:43-163` | ✅ 保留，这是对的 |
| (b) 到点提醒编排（通知 / 震动 / 声音 / 拉起悬浮窗） | `:330-492` | `alarm/`（已有 `AlertDispatcher`，却只被 UI 预览用） |
| (c) 序列悬浮窗数据聚合 | `:184-326` | `domain/`（纯文本映射）+ `service/` |
| (d) 4 个前台服务启停编排 | `:220-237`、`:399-412` | `service/OverlayManager` |
| (e) 默认数据播种 + DB 打开错误处理 | `:496-524` | `data/` |

**(c) 是最典型的错位**，任务里举的例子完全成立：
`ExtApplication.kt:252-290` 的 `buildSequenceOverlayInfo()` 把 `Phase`
翻译成 10 个**展示字段**（`stepCaption` / `countdownText` / `awaitingConfirm` …）——这是视图模型；
翻译结果类型 `SequenceOverlayInfo` 被声明成 `internal` 放在 Application 层（`:548-567`），
注释（`:125-127`）自己解释"public 属性不能暴露 internal 类型（编译错误）"——
**编译器报警是对的，被压下去了**。
为了拼一个序列名，还引入了 3 个 `@Volatile` 字段（`:301-326`）；
为了判断是否显示，**每 200ms 查一次 `Settings.canDrawOverlays`**（`:217-219`）。

**后果**：Application 层直接连 `Room DAO`、`DataStore`、`Settings.canDrawOverlays`、
`NotificationManager`、`Vibrator`、4 个 Service 的 start/stop —— **它没有一行可被单测覆盖**，
而它恰恰是全局最复杂的逻辑。

**建议（3 步，每步独立可验证）**

1. `domain/SequenceOverlayText.kt`：`fun overlayTextOf(phase: Phase, name: String): SequenceOverlayInfo?`，
   把 `:252-290` 原样搬走 + **加 4 个单测**（Running / AwaitingConfirm / Idle / Finished）。
   类型归属正确后，`internal` 的限制自然消失。**不动任何 Android 代码，风险极低。**
2. 200ms 轮询（`:200-244`）改成
   `combine(phase, overlayEnabled, sequenceDao().observeAll())` + `distinctUntilChanged()`：
   序列名直接来自 Room，3 个 `@Volatile` 字段全部删除；`canDrawOverlays` 改成仅在
   `shouldShow` 变化时查一次。
3. `service/OverlayManager.kt` 统一 4 个服务的启停，Application 只留一行调用。

### 3.2 🔴 `service/` 4 个前台服务各自实现一遍同样的东西

| 功能 | 份数 | 位置 |
|---|---|---|
| `createChannel()` | **4** | `TimerOverlayService.kt:259`、`SequenceOverlayService.kt:352`、`AlertOverlayService.kt:268`、`SequenceService.kt:38` |
| `buildNotification()` | **4** | `TimerOverlayService.kt:270`、`SequenceOverlayService.kt:364`、`AlertOverlayService.kt:277`、`SequenceService.kt:54` |
| 拖动实现 | **2** | `TimerOverlayService.kt:126-143`、`SequenceOverlayService.kt:195-232` |
| `openApp` / `PendingIntent.getActivity` | **4** | `TimerOverlayService.kt:271-279`、`SequenceOverlayService.kt:332-336`、`AlertOverlayService.kt:260-264`、`SequenceService.kt:55-62` |
| `SDK_INT >= O ? startForegroundService : startService` | **3** | `TimerOverlayService.kt:297-301`、`SequenceOverlayService.kt:417-421`、`AlertOverlayService.kt:312-316` |
| `canDrawOverlays` 早退 | **2** | `TimerOverlayService.kt:69-74`、`SequenceOverlayService.kt:101-106` |

**建议**：新建 `service/OverlaySupport.kt`（约 80 行无状态工具：`channelOf` / `ongoingNotification` /
`startOrStop` / `attachDrag`）。4 个服务各删 20-60 行，不改变架构。

### 3.3 🔴 `ui/` 直接调 DAO 85 处，`PanelsScreen` 一个函数 1276 行

**规模事实**：`fun PanelsScreen(...)` 从 `:72` 到 `:1348`，**单函数 1276 行**，内含
**14 类业务写操作**、**16 个 `var` 对话框开关**（`:124-166` 一片）、**22 个 `collectAsState`**。

**它已经在犯这类错，而且同一个坑踩了两遍**：

- `:133-152` 的对话框开关全是普通 `remember`，切标签即丢
  （`MainActivity.kt:296-298` 只用 `SaveableStateProvider` 保 `rememberSaveable`）。
  于是"填了一半的计时器编辑框 / 正在确认的 DDL 第二步"在切标签后**静默丢失**。
- `:230-235` 的 `LaunchedEffect(toggleViewSignal)` 用 `if (toggleViewSignal > 0)` 判断，
  而该 signal **整个 Activity 生命周期单调递增、不复位**。`PanelsScreen` 被销毁重建时
  effect 首次执行且信号仍 > 0 → **视图模式莫名翻转一次**。`:231` 的注释声称"首次进入不会触发"——
  **这是错的**，只在"Activity 第一次创建且用户没点过"时成立。
  同一文件 `:179-210` 用 `lastHandledActionTick` 专门解决了这个问题（注释还详细写了这个坑），
  **但视图切换那条路径没照做**。

**跨层依赖清单**

| ui 文件 | 依赖 | 依据 |
|---|---|---|
| `PanelsScreen.kt` | `data` 6 个 DAO、`settings` 5 个 Flow、`domain` 3 个类型 | `:107-119`、`:128`、`:366` |
| `HomeScreen.kt` | `data` 2 个 DAO、`domain.PanelRunner/TimerKind`、直接写库 | `:57`、`:193`、`:209`、`:228-256` |
| `SettingsScreen.kt` | `io.BackupManager`、`service.TimerOverlayService`、`android.provider.Settings` | `:51-52`、`:103`、`:376-380` |
| `AlertsScreen.kt` | `alarm.AlertDispatcher`、`alarm.HeadphoneSoundAlerter`、`data.alertProfileDao` | `:37-38`、`:138`、`:156` |

其中 **UI 反向控制 service** 最该注意：`SettingsScreen.kt:376-380` 在 UI 里直接
`TimerOverlayService.start/stop`，而 `ExtApplication.kt:399-412` 也在做同一件事。**两处都在启停同一个服务。**

**建议（不引 ViewModel 的可行做法）**：本项目已有 AGENTS.md 认可的 `rememberXxxState` 模式（§1.4，
只是用错了）。正确做法是**把"动作"也一起抽**：

```kotlin
// panels/PanelActions.kt —— 只依赖 data / domain / settings，零 Compose 类型
class PanelActions(
    private val db: AppDatabase,
    private val runner: PanelRunner,
    private val engine: StepSequenceEngine,
    private val scope: CoroutineScope,     // 调用方传 rememberCoroutineScope()
) {
    suspend fun createTimer(...): Long            // §2.15 的唯一建法
    suspend fun deleteTimer(panelId, timerId)     // §2.6
    suspend fun renameTimer(timerId, label)       // §2.4
    suspend fun deleteSequence(seqId)             // 级联 + engine.stop
    suspend fun deletePanel(panelId)              // §2.18
    suspend fun persistOrder(ordered)             // 一份实现
    fun tapTimer(timer: TimerItem)                // §2.5 的唯一点击语义
}
```

`PanelsScreen` 里 65 处 DAO 调用会降到 ~0。**先只搬 4 个已确认有 bug 的**
（`deleteTimer` / `renameTimer` / `persistOrder` / `tapTimer`），每个都能上单测。

### 3.4 🟠 重复实现清单（逐条核对过）

| # | 逻辑 | A | B | 差异 |
|---|---|---|---|---|
| 1 | `deleteSequenceCascade` | `PanelsScreen.kt:312-333` | `SequencesScreen.kt:166-186` | 两份都在注释里承认"和另一处保持一份实现"，**然后各写一份**；A 少清 `running`，B 少清 `focusSequenceId` |
| 2 | `persistOrder` | `PanelsScreen.kt:344-364`（活跃） | `PanelState.kt:239-261`（死） | 逐字相同 |
| 3 | `gridEntries` | `PanelsScreen.kt:282-296` | `PanelState.kt:224-236` | 相同 |
| 4 | 22 个数据订阅 | `PanelsScreen.kt:119-380` | `PanelState.kt:49-137` | 相同（已死） |
| 5 | 面板成员重建 | `PanelsScreen.kt:1019-1032`（逐个 `removeRef` + `upsertRefs`） | `BackupManager.kt:162-170` | A **无事务**，部分失败会丢成员 |
| 6 | 序列步骤重建 | `PanelsScreen.kt:452-470`（删光再插） | `BackupManager.kt:176-183` | A **无事务** |
| 7 | 计时器创建 | `PanelsScreen.kt:1166-1195` | `HomeScreen.kt:228-256` | 字段规则不同（§2.15） |
| 8 | DDL 创建 | `PanelsScreen.kt:1240-1309`（`commitDeadline`） | `PanelDialogs.kt:247-299` + `PanelsScreen.kt:1172-1193` | 一个写 `locked=true` + reminders，一个都不写 |
| 9 | 悬浮窗配色 | `service/OverlayDialView.kt:128-132`（十六进制字面量） | `ui/theme/ExtTheme.kt:44-49` | 两份字面量，主题切换时悬浮窗不跟着变 |

### 3.5 🟠 职责错位的类（逐个点名）

| 类 | 错位点 |
|---|---|
| `ExtApplication.kt`（567） | 5 种职责（§3.1） |
| `PanelsScreen`（单函数 1276 行） | 订阅 + 22 状态 + 14 类写操作 + 渲染（§3.3） |
| `PanelDialogs.kt`（497） | 对话框直接 `new AiFeatures`（`:96`）并调估时（`:152-165`）——领域逻辑写在 UI 文件里 |
| `HomeScreen.kt` | 时钟 + **计时器落库**（`:228-256`，`private fun` 无法复用） |
| `SettingsScreen.kt`（594） | 设置 + **备份导入导出**（`:114-138`）+ **启停悬浮窗服务**（`:376-380`）+ 权限引导（`:396-421`） |
| `alarm/AlertDispatcher` | 声明"UI 层只调用 dispatch/stopAll"（`:16`），**实际只有 UI 预览在用**，真正的到点警报在 Application 里手写（§2.2） |
| `service/SequenceService.kt`（95） | 只有一个调用方 `SequenceAlarmReceiver.kt:17`，而 `ACTION_ALARM`（`:22`）**全工程无发送方** |
| `service/SequenceAlarmReceiver.kt`（24） | Manifest 注册了（`AndroidManifest.xml:100-102`），**死代码** |
| `service/BootReceiver.kt`（18） | `// TODO`（`:16`），每次开机空跑 |

**两个 Receiver + `SequenceService` 合计 137 行是 100% 死代码**，但会出现在用户的通知设置里。
**建议**：删 `SequenceAlarmReceiver` 与 `SequenceService`（含 Manifest 条目）。

### 3.6 🟠 `domain/` 被 UI 打穿

1. **`PanelRunner` 的 lead 数据来自 UI**：`leadMinutesOf` 由 `PanelsScreen.kt:1300` 写入，
   却被 `domain` 的 `tick()` 读取（`PanelRunner.kt:255-261`）。
   一个纯 Kotlin 类的行为取决于 UI 有没有记得调用 —— **这就是 §2.1 那个 bug 的结构性原因**：
   没人会想到"冷启动时要重新喂一遍"。
2. **`DeadlineCalculator.formatRemaining` 承担了表现层职责**（`"${h}h%02dm"`），
   且被 `ui` / `service` 共 12 处调用。格式化属于表现层。

**建议**：`PanelRunner.start(timer, leads)` 把 leads 变成显式参数；
`formatRemaining` 搬到 §2.10 的 `util/TimeFormat.kt`。

### 3.7 🟠 备份导出存了两份面板顺序，导入只读其中一份

- `buildBackup()` 同时导出 `panelRefs`（`BackupManager.kt:59`、`:83`、`:112`）
  和 `PanelDto.timerRefs`（`:80-82`），后者**丢失 order**。
- 导入时 `:162-170` **只读 `timerRefs`**，`backup.panelRefs` **完全忽略**。
- 同时 `TimerItem.position` 原样导入（`BackupFormat.kt:195`），而网格排序用的是 `position`
  （`PanelsScreen.kt:293`），`order` 用的是 `mapIndexed` 下标（`BackupManager.kt:166`）。
  **两套顺序，导入后可以不一致 → 面板内顺序与导出前不同。**

另：`BackupFile.CURRENT_SCHEMA = 2` 的注释描述了 v1→v2 的迁移意图（`BackupFormat.kt:38-44`），
但代码里**只有 `:135-139` 的"版本太高则拒绝"，没有任何按版本分支的迁移函数**。

**建议**：schema 升到 3 时删掉 `panelRefs`（`ignoreUnknownKeys = true` 保证 v2 仍可导入），
并用 order 覆盖 position。

---

## 4. 最危险的三个位置

### 🥇 第 1 位：`ui/panels/PanelsScreen.kt` 的单一巨型 Composable（`:72-1348`，单函数 1276 行）

**为什么最危险**

1. **规模**：比 `ExtApplication` 还大一倍多。任何 `var` 作用域写错、任何 `LaunchedEffect` 的 key 写错，
   都在整页生效。
2. **它已经在犯这类错，且同一个坑踩了两遍**：`:133-152` 的 7 个对话框开关是普通 `remember`
   （切标签丢输入）；`:230-235` 的视图切换判据在组件重建后会重复执行（视图莫名翻转），
   而同文件 `:179-210` 已经为**同样的模式**写过正解却没推广过去。
3. **它是唯一同时握有 DAO、Runner、Engine、Settings 的地方**：§2.4 / §2.5 / §2.15 / §2.18
   的规则都在这里各自为政，新增任何一个功能都会长出第 N 套实现。
4. **行数最多且 0% 可测**：`ui/panels/` 下 7 个文件共约 3572 行，**一行都无法被现有测试覆盖**。

**下一次最可能出的 bug**：再加一个 `var` 或再往 `onClick` 加一个分支 → 状态串台 /
点击语义出现第 4 种实现。

**最小改法**：抽 §3.3 的 4 个动作（-200 行且可测）；7 个开关改 `rememberSaveable`（7 × 1 行）；
`:230-235` 照 `:179-210` 补 `lastHandledViewTick`（3 行）。

### 🥈 第 2 位：`domain/PanelRunner.kt` 与它在 `ui` 里的 6 个调用点（`PanelRunner.kt:124-332`）

**为什么第二危险**

1. **它是全局唯一计时真源**：错了则卡片、全屏、悬浮窗、通知、震动**五个出口同时错**。
2. **同一个动作已有 3 种判据**（§2.5 的表），而 AGENTS.md 专门为它写了一整节 ——
   说明这个文件历史事故密度最高。
3. **仍有一个活的重置 bug**：已超时 → 暂停 → 全屏点中央 → `clear() + start()`（§2.5 场景 2）。
   这条路径用户**每天都走**。
4. **`expired` 对正计时器恒 false**（`total == 0` 使 `:42-43` 的两个分支都不成立），
   而 `startStopwatch` 造出的正是 `total = 0`（`:186`）。任何想给正计时加提醒的代码都会踩空。
5. **`tick()` 双分支**（`:246-250`）：非 deadline 分支用 delta 累加，delta 来自
   `System.currentTimeMillis()` 差值（`:138-143`）—— 用户改系统时间时它会跳变，而 DDL 分支反而稳。

**最小改法**：新增 `fun tap(timer: TimerItem): TapResult` 作为唯一点击语义并替换 4 个调用点，
补 6 个 `runTest`（`StepSequenceEngineTest.kt:54` 的 `newEngine` 写法可直接照抄）。

### 🥉 第 3 位：`AppDatabase.kt` 的迁移链 + `BackupManager.kt` 的导入（`AppDatabase.kt:322-332`、`BackupManager.kt:126-244`）

**为什么第三危险**：前两位是"看得见的错"，这一位是**"数据没了但你不知道"**。

1. `fallbackToDestructiveMigrationOnDowngrade()`（`AppDatabase.kt:329`）在**降级安装**时**静默删库**。
   CI 产物分发场景里回滚旧 APK 是常事，而 `ExtApplication.kt:502-509` 的提示**接不住它**。
2. `wipeAll()` 漏删 `panel_timers`（`BackupManager.kt:229-244`）。
   目前 `replaceExisting` 在 UI 上恒为 false（`SettingsScreen.kt:132`），属"埋着的雷"。
3. **导入没有事务**：`import()`（`:126-227`）是一串独立 DAO 调用，中途失败（`:226` 会捕获并返回 `Failed`）
   **已写入的部分不回滚**——用户看到"导入失败"，库里已经多了一半数据。
4. `CURRENT_SCHEMA` 无版本分支：靠"新字段带默认值"蒙混，字段**语义**一改就没有兼容路径。

**最小改法**（三项各 1 行）：删 `fallbackToDestructiveMigrationOnDowngrade()`；
`import()` 主体包 `db.withTransaction { }`；`wipeAll()` 补 `panel_timers`。

---

## 5. 建议的演进顺序（按收益/风险排，不要一次全改）

> 原则：**先只改行为不搬文件；再搬纯函数并加测试；最后拆大文件。**
> 每一条独立成一次提交，遵循 AGENTS.md「推得碎比推得多重要」。

| 步 | 改动 | 收益 | 风险 | 验证方式 |
|---|---|---|---|---|
| **0** | 修 §0 的四处过期文档（版本 7、65 个测试、fallback 已改、75 个文件） | 防下一个人按错文档推迁移 | **零** | 文档 diff |
| **1** | 删 `panels/PanelState.kt`（-262）+ 删 `SequenceAlarmReceiver` / `SequenceService`（-119 + 2 条 Manifest） | 消除"假重构"与死服务 | **极低**（全工程零调用，已 grep 确认） | `resolve.js` 全绿 |
| **2** | 删 `fallbackToDestructiveMigrationOnDowngrade()`；`import()` 包 `withTransaction`；`wipeAll` 补 `panel_timers` | 挡掉两条静默毁数据路径 | **低**（不碰业务逻辑） | 手工降级安装试 |
| **3** | 抽 `util/TimeFormat.kt`，合并 §2.10 的 6 个格式化实现 | -40 行；`service` 不再抄 UI 的 private | **低** | 纯函数单测 |
| **4** | `PanelRunner.tap()` 统一 4 个调用点；`expired` 补 stopwatch 说明 | 修 §2.5 的全屏重置活 bug | **低**（纯 Kotlin） | `runTest` 单测 |
| **5** | `PanelsScreen.kt:133-152` 开关改 `rememberSaveable`；`:230-235` 补 `lastHandledViewTick` | 修"切标签丢输入"与"视图莫名翻转" | **低** | 真机试 |
| **6** | 改名不再 `clear()`（§2.4）；改提醒配置同步运行时（§2.14）；`locked = keepDeadline`（§2.16） | 修"改个名计时器被重置" | **中**（要真机） | 真机 |
| **7** | 新建 `panels/PanelActions.kt`，先迁 4 个已确认有 bug 的动作 | `PanelsScreen` -200 行且可测 | **中** | 单测 + 真机 |
| **8** | `DurationRange` 统一三套时长口径（§2.8）；阈值色阶走 `trafficStepColor`（§2.9） | 修长计时器"满格不动"、设置页色不对 | **中** | 真机看盘面 |
| **9** | 接上提前提醒全链路 + DDL 冷启动恢复（§2.1 + §2.21） | 一个写满全栈却没接通的功能真正可用 | **中高**（后台通知） | 真机 |
| **10** | `ExtApplication` 三步拆解（§3.1） | 降到 ~250 行，首次有可测的编排逻辑 | **中**（涉及服务） | 单测（步骤 1）+ 真机 |
| **11** | `AlertDispatcher` 接上到点警报（§2.2） | 修"警报页开关拨了没反应" | **中**（振动/手电筒） | 真机 |
| **12** | 抽 `data/CascadeDelete.kt` 统一 5 条删除路径（§2.18） | 消灭"计时器凭空消失" | **中** | 内存库单测 + 真机 |
| **13** | `PanelsScreen` 继续拆成 `PanelsTopBar` / `PanelGridView` / `PanelDialogsHost` | 文件规模可控 | **高**（无测试） | 真机逐项回归 |

**不建议做的**（明确说"别动"）：

- ❌ ViewModel / Hilt / Navigation-Compose —— 与 AGENTS.md 的刻意选择冲突；
  当前痛点（§3.1/§3.3）的根因是"动作逻辑写在 UI 里"，不是"缺脚手架"。
  `PanelActions`（普通 class + `rememberCoroutineScope`）能解决 80%。
- ❌ 拆 Gradle 多模块 —— 75 个文件、1 个 module，只会让 CI 更慢。
- ❌ 给实体加 `@ForeignKey` —— 会改变迁移行为；当前问题是"删除路径没级联"，
  `CascadeDelete` 集中处理比数据库约束更灵活（外键在"部分导入"场景会很痛）。

---

## 6. 附：本次量化统计（可复核）

| 项 | 数值 | 采集方法 |
|---|---|---|
| Kotlin 文件 / 行数 | 75 / 14,570 | 递归枚举 + 行计数 |
| `runCatching` | 64 | grep |
| `Log.*` | 25 | grep |
| `logCatching*` | 9，**全在 `ExtApplication.kt`** | grep |
| `ui/` 直接 DAO 调用 | 85（PanelsScreen 65） | grep `(db\|database)\.\w+Dao\(\)` 按文件聚合 |
| `appScope.launch` | 9 | grep |
| `while (true)` / `while (isActive)` 常驻循环 | 9 | grep |
| 单元测试 | 4 文件 / 65 个 `@Test` | grep `@Test` |
| 逐字重复函数体 | 1 组（`clockOf` × 2） | 自写脚本：去注释去空白后比对 |
| 未使用 import | 2（`unused2.js` 漏报 1，误报 1） | 自写逐条扫描 |
| 四个静态检查 | 全部通过 | `resolve` / `unused2` / `checkbraces` / `kotlin_lint` |

**静态检查全绿 ≠ 没有 bug**：本报告 §2.1–§2.7 全部是"能编译、检查也过"的行为错误。

---

## 四、2026-11-29 体验改造（8 项）

这一轮不是"复审报告里的问题"，而是用户直接提的 8 条体验问题。记在这里是因为
其中三条改动了**入口拓扑**，不写下来下次接手会看不懂为什么按钮不在原地。

### 4.1 入口拓扑（改完之后）

| 入口 | 现在做什么 | 以前 |
|---|---|---|
| 首页第一个大按钮 | 🧠 整理念头（碎念 → 序列） | 创建倒计时 |
| 首页第二个大按钮 | 创建 DDL（不变） | 同 |
| 面板页 FAB | **AI 懒人版**：一句话 → 模型判断单个计时器 or 序列 | 手动对话框 |
| 长按底栏「面板」菜单 | 新建序列 / **手动创建倒计时** | 新建序列 / 整理念头 |

两条约束（都写进了 `AGENTS.md` 已知问题）：

1. **AI 关闭时 FAB 必须回退到手动对话框** —— 否则关掉 AI 的用户完全无法加计时器。
   判断收在 `PanelsScreen.onFabClick`，没让外壳自己去读设置。
2. **整理念头只有一份实现**：`AiCompileFlow` + `AiCompileFlowHost`。
   首页按钮和「懒人版判定为序列」都走它 —— 这个项目历史上多次因为
   "同一件事两条路径"而出 bug（DDL 不自动开始 / 提醒不落库）。

### 4.2 删除确认的设计

总开关 ∧ 每类单开（`ConfirmTarget` 五类），判据是纯函数
`shouldConfirmDelete(master, target, enabled)`。

- 闸门放在**组合根**（`PanelsScreen.guardedDelete`），外壳与各 overlay 只调用，
  不各自读设置、不各自拼确认框（那种写法迟早漏一处）。
- 原来序列删除有一个独立的 `SequenceDeleteConfirm`，现在删掉、统一走闸门 ——
  否则会出现「先问一次闸门、再问一次对话框」的双确认。
- 待确认项只放 `remember`，**不进 `rememberSaveable`**：进程重建后不该重放删除。

### 4.3 锁屏显示的三条事实

1. `TYPE_APPLICATION_OVERLAY` 的窗口**不会**显示在锁屏之上，这是系统限制 ——
   所以锁屏悬浮窗只能是一个 `setShowWhenLocked(true)` 的透明 Activity
   （`ui/LockOverlayActivity`，复用 `OverlayDialView` 画圆盘）。
2. Android 10+ 后台启动 Activity 需要 `SYSTEM_ALERT_WINDOW`。没有权限时
   **明确降级为仅锁屏通知**（`LockScreenPolicy.shouldShow` 的第五个条件 + logcat 记录 +
   设置页红字），不静默失败。
3. 渠道的 `lockscreenVisibility` 一旦创建就**改不动**（实测写入后仍是
   `NO_OVERRIDE=-1000`）。而 NO_OVERRIDE 正好由每条通知自己的 visibility 决定，
   所以在 `postNotification` 里逐条设 `VISIBILITY_PUBLIC` 才是正确做法。

### 4.4 估时的两个层次

| 入口 | 范围 | 带难度/背景 |
|---|---|---|
| 新建/编辑计时器「⏱ 估一下」 | 单个活动 | ✅ 本轮补上 |
| CompileReviewDialog「估时并生成」 | 整张列表 | ✅ 早就有 |
| 序列编辑器每阶段「⏱」 | 单条阶段 | ✅ 本轮新增 |

实现上三者共用 `LlmPrompts.estimateUser/estimateListUser` 的参数约定：
**给了就各占一行，不给就整行不出现**（不留空壳让模型编）。

### 4.5 警报页视图误切换（真 bug）

与 `PanelsScreen` 早先修过的是同一个坑：`if (tick > 0) 切换`。
tick 由导航层持有、切过一次就永远 > 0，于是每次重建都再切一次。
判据抽成 `domain/UiSignals.shouldHandleToggle(signal, lastHandled)`，两个页面共用，
并有 `ToggleSignalTest` 钉住（反向验证：改回 `signal > 0` 时 4 个里 3 个失败）。

### 4.6 AI 对话框：重新生成 + 草稿保留（用户反馈「字白打了」）

用户原话：「加计时器以后对 ai 结果不满意或者调整难度颗粒度以后不能重生成结果，
只有采用和取消，那我字不是白打了」。

两个独立的坑：

1. **没有「重新生成」入口**。结果生成后确认按钮只会变成「采用」；
   而改颗粒度/难度并**不会**清掉旧结果 —— 于是旧结果一直挂着，用户没有重算的路。
   现在：有结果时确认区变成 **取消 / 重新生成 / 采用** 三个按钮；
   改任一参数会把预览标成「参数已改，这是**旧参数**的结果」（红色提示），
   点「重新生成」用**当前输入 + 当前参数**重算，输入框里的字原样保留。
2. **取消会清草稿**。原来是「有结果就清草稿」（`if (result != null) ""`），
   于是"生成了结果但不满意 → 取消"会把用户打的字一起清掉。
   现在判据是 `domain/AiDialogDraft.draftToPersist(applied, input)`：
   **只有真正点了「采用」** 才清，其它任何关闭路径都保留。

顺带：AI 调用抽成 `runOnce()`，首次生成与重新生成走**同一段**逻辑
（避免两个入口的失败处理慢慢分叉，这正是这个项目反复踩过的模式）。

### 4.7 长序列（26 个阶段）的两个丢数据问题

用户在真机上建了 26 个阶段的序列，报了两件事。两件都不是"渲染错了"，而是
**状态只在内存里**。

#### (1) 编辑序列不保存，切页面就丢

`SequenceEditorScreen` 的名称 / 超时 / 阶段草稿全在 `remember(sequence.id)` 里，
而 `PanelsScreen` 切标签会被 `SaveableStateHolder` 保存并在回来时重建 ——
普通 `remember` 一律丢。26 个阶段重排一次成本极高。

修复（两步，缺一不可）：
- `editingSequenceId` 改 `rememberSaveable`：切走再回来，**编辑器自己会重新打开**；
- 草稿持续写入 DataStore（`seqedit:<id>`，JSON，600ms 防抖），回来时弹窗
  「发现未保存的修改 / 恢复 / 丢弃」。选「恢复」才覆盖，选「丢弃」清草稿。
  「保存」成功后清草稿；「取消」= 丢弃。

为什么不用 `rememberSaveable` 存草稿：阶段数量大、需要自定义 Saver，
而且跨标签不保证；DataStore 与组合生命周期无关，更稳。

#### (2) 归档只在序列结束时写

`StepSequenceEngine` 把跑过的阶段攒在内存 `stepRuns`，**只有 `emitEnded()`
（跑完/被停）时**才一次性写归档。于是：
- 进程被系统杀掉 → 之前完成的阶段全没归档；
- 用户做完前几个阶段后把它们从序列里删掉接着做后面 → 那些记录直接消失。

修复：新增 `onStepArchived(run, seqId, seqName)`，在 `settleCurrentStep()`
（确认/跳过/停止都会走到）里**立即**回调；`ExtApplication` 收到就写一条。
转换逻辑抽成 `domain/SequenceStepArchive.build(...)` 纯函数（标签前缀、区间、
completed 判据、太短不归档），有单测。

标签格式统一走 `domain/sequenceStepLabel()`：`序列名 · 阶段名` —— 归档表没有
「属于哪次序列」的列（用户明确不改库结构），这个前缀就是唯一归属线索，
所以暂停占位行与每步记录必须用同一格式。

`onSequenceEnded` 保留但只剩收尾职责（把暂停时的 ongoing 占位行结算掉）。

#### (3) 顺带对齐的两处"会丢输入"

- 「✨ 拆解」对话框原来不存草稿（取消就丢），而「整理念头」「加计时器」都存 ——
  现在三处一致，按计时器 / 序列+条目下标隔离草稿。
- 「整理念头」第二步（调顺序/难度/背景）关掉后原来直接清空；现在把调整结果
  暂存在 `AiCompileFlow.reviewItems`，再点「整理念头」**直接回到上次调过的界面**。

### 4.8 序列悬浮窗：数字 → 圆盘；超时弧一圈 15 分钟

用户需求：「序列悬浮窗改成轮盘」「只需要把那个数字倒计时改成轮盘」「超时以后轮盘也要动」
「计时时间到以后所有正计时圆弧走一圈改成十五分钟」。

- 布局保留原有三行文字结构，**只把中间的大号数字换成圆盘**：
  序列名 / `OverlayDialView`（中央剩时间 + 扇形剩余比例）/ 阶段名。
- 复用计时器悬浮窗同一个 `OverlayDialView`，视觉与主界面一致；`SequenceOverlayInfo`
  因此新增 `remainingMillis` / `totalMillis` 两个字段（原来只有格式化好的文本，画不出弧度）。
- 阶段走完等确认：扇形**画满整圈**（不是清零）+ 中央正计时 `+MM:SS` + 外沿转圈。
- 超时/等确认的转圈弧：`OverlayDialView.spinFraction`（0..1）由调用方按
  `spinFractionFor(overtimeMillis)` 给出 —— **一圈 15 分钟**，位置即"超时多久"，
  不再是与时间无关的匀速装饰；兜底自走周期也同步改成 15 分钟。
- 转圈弧单独配色 `spinColor`：超时时扇形是画满的，同色弧几乎看不见
  （实测截图里红弧压在红盘上只有一条若有若无的线）。
- 显示规则抽成 `service/SequenceOverlayDisplayMap.of(...)` 纯函数（8 条单测），
  Service 里只 set 字段。

