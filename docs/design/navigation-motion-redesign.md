---
status: active
updated: 2026-12-28
---

# 页面切换动效重构设计

> 本件是 hci-optimization epic 的设计 SSOT，记录「页面切换动画让人不舒服」的盘点、整体重构方案、美学与人机交互评估结论，以及拍板落地的参数与任务清单。动效令牌权威源仍是 `StMotion`（经 ui-design §3.3 对齐），本件负责**语义分层与编排决策**；参数经本件拍板后回写 ui-design §3.3 与 `StMotion`。

## 背景与问题定性

用户反馈「页面切换动画很不舒服」。全仓盘点后确认：项目真正生效的页面级动画只有两类，集中在导航宿主；其余切换点均为瞬切。

| 类别 | 落点 | 现状参数 |
|---|---|---|
| 核心：NavHost 四向转场 | `ui/nav/ShiguangNavHost.kt` | 220ms `easeOut = Cubic(0,0,0.58,1)`；新页整屏 ±100% 宽滑入、旧页 ∓25% 宽视差；全程零淡入、两页不透明 |
| 壳层 chrome：底栏隐现 | `ui/shell/ShiguangAppShell.kt` | `AnimatedVisibility + slideInVertically { it }`，位移 = 72dp 栏高，时长/曲线走 M3 默认 spring；仅 `nav_auto_hide` 开启时触发 |

明确无动画的切换点：`AppGate` 引导→主框架、`SchedulePage` 日/周/月与横滑翻页、顶部大标题（源码注释明确「瞬切，不做收展」）、`TieredConfirmCard` 展开。浮层 sheet 走 Material3 内建转场，无自定义 spec。

非页面切换的微动画（长按坍缩 300ms / 右滑融化 400ms / 安全线 spring 0.75·400 / 回位滚动 250ms）经盘点符合设计规格，不在本次范围。

## 根因诊断

「不舒服」不是某个参数写错，而是**一套「整屏水平推动」动画被同时用于三种不同语义的导航**：

1. **平级 Tab 误用层级空间语义**。底部三 Tab 是平级关系，Material/iOS 惯例是淡变或瞬切；整屏推动传递了「进入下一级」的错误空间信号，主观像「切个 Tab 在翻书」。
2. **push/pop 方向摇摆**。`navigateTab()` 用 `popUpTo(start) + saveState/restoreState + launchSingleTop`；目标 Tab 曾驻留栈中时，Navigation 2.10.2 可能按 pop 处理（触发镜像的 `popEnter/popExit`），否则按 push。点不同 Tab 时动画方向左右翻转，这种不一致性比动画本身更难忍受。
3. **视差 + 大幅位移 + 尾部急停三重诱因**。新页走 100% 屏宽（360–420dp）、旧页走 25%，两页同时运动 → 前庭系统最不耐受的双重运动矢量；`easeOut` 尾部急减速，新页已就位而旧页仍在漂 → 收尾拖沓的悬置感；两页全程不透明、无 alpha 过渡 → 交界生硬。
4. **chrome 与内容节奏打架**。导航瞬间顶部标题瞬切、页面内容滑动；开启 `nav_auto_hide` 时底栏 72dp spring 滑入并发；Snackbar 浮动/常规布局瞬切换位。多种节奏混杂。
5. **系统返回冲突**。Manifest 已开 `enableOnBackInvokedCallback`，Android 14+ 的 predictive back 预览与自定义 25% 位移 pop 转场不同步，返回手势呈「两段式」。

## 一个被证伪的约束：残留与半透明无关

现行规范 `ui-design §3.3` 写「零透明叠放、零淡入淡出——半透明淡入致旧页内容透出=残留」。查 devlog 2026-11-18 记录，「清单跳转页面有残留」的真实根因是**子路由未归所属 Tab**（`hasRoute` 精确匹配带参路由失效，底部选中与标题恒落「设置」分支），修复手段是路由归族前缀匹配——与动画层无关。

该错误归因催生了当前这套让用户难受的「零透明 + 视差滑动」规则。本方案据此解除「零透明」枷锁。

但 Compose `AnimatedContent`（NavHost 转场的底层）有一条必须顺应的 z 序事实：`targetContentZIndex` 默认 0f，同值时**进入页（target）绘制在退出页（initial）之上**；Navigation 未给目的地设 zIndex（`ContentTransform` 的该构造参数在 NavHost 内部固定为 0f，NavHost **未暴露** zIndex 回调、`EnterTransition`/`ExitTransition` 对象本身也不带 zIndex），于是 Push 正常（新页在上），Pop 返回时上一页作为 target 被顶到最上层——这就是 2022 年那个官方层级 bug 的形状。

**注意**：早期方案设想「按 backStack 序显式设 zIndex」在 navigation-compose 2.10 的公开 API 下**做不到**（zIndex 只在底层 `ContentTransform` 构造参数里，NavHost 封装后写死）。强改只能给每个 composable 根节点挂动态 `Modifier.zIndex`（按 backStack 位置算权重），但 `saveState`/多栈切换易生状态竞态。**本方案采纳「动效配合法」**：不碰 zIndex，让所有位移都由 target 页执行——Push 由新页（target）从右滑入覆盖旧页，Pop 由上一页（target）从左滑入覆盖当前页（当前页原地淡出）。这是 M3 `SharedAxisX` 的标准做法，100% 顺应「进入页恒在顶层」的渲染序，零层级调试成本。

## 方案：按导航语义分层的动效体系

### 三类语义

| 语义 | 触发 | 动效 | 参数 |
|---|---|---|---|
| 平级切换 Tab | 底部三 Tab | **顺序淡变（旧页先 `fadeOut` 至背景、新页后 `fadeIn`，两页前景零时间重叠）**，零位移 | 总 120ms 分两半程：旧页 0–60ms 淡出、新页 60–120ms 淡入；同色背景恒定无闪屏，规避 Crossfade 半透明前景叠加的「设置→日程」残影（2026-12-28 真机确认回改，见 §风险） |
| 层级下钻 Push/Pop | 子路由 `navigate()` / `popBackStack()` | **位移恒由 target 页执行**（顺应进入页在顶层）：Push=新页自右滑入 + 旧页原地微暗淡出；Pop=上一页自左滑入覆盖当前页 + 当前页原地淡出。不碰 zIndex | 220ms，曲线 `emphasizedDecelerate = Cubic(0.05,0.7,0.1,1)`（长尾、响应跟手），位移约 30% 屏宽 |
| 浮层 Overlay | sheet / dialog | 保持系统内建，不与页面转场并发 | 系统默认 |

> 曲线取舍：`emphasizedDecelerate` 起步 5% 时间走完 70% 进度（跟手），但正因「跳」，对已抱怨动画晃的用户需真机复核；备选折中曲线为标准 `fastOutSlowIn = Cubic(0.4,0,0.2,1)`。两者都进 `ShiguangNavMotion` 决策表，真机 A/B 后定稿，不写死在 UI 层。

**Predictive Back 独立分支（2.10.2 必须处理）**：Manifest 已开 `enableOnBackInvokedCallback="true"`。navigation-compose 2.10 的手势返回走 `inPredictiveBack` 分支，调用 `predictivePopExitTransition`，**页面级 `popExitTransition` 不会被调用**，默认动画是 `scaleOut(0.7f)` 且无 fade（「缩到 70% 后凭空消失」）——这才是「两段式/不跟手」的真正机制，而非简单的动画叠加。且 `predictivePopEnter/ExitTransition` 只能在 `NavHost` 级配置（destination 级字段是 internal 未开放）。

落地细节：`predictivePopExitTransition` 的接收者是 `AnimatedContentTransitionScope<NavBackStackEntry>`，**带 `swipeEdge: Int` 参数**；分派时 `initialState.destination` = 正被滑出的当前页（from），`targetState.destination` = 退回目标（to）。该转场随手势 progress 由 `SeekableTransitionState` 实时驱动——**严禁写 `delayMillis`**（手势 10% 时不动、30% 突然跳变，制造新的不跟手）。语义层增加「是否系统手势返回」维度，`ShiguangNavHost` 显式传入并按 from 路由分派；新增页面须同步更新分派表。

**Predictive 分支形态定版（2026-11-23 用户拍板：覆盖式零 alpha）**：初始方案的「纯连续 fade + 短距位移」真机自测发现进入页半透明透底，底层复核为结构错误——NavHost 内**进入页恒在上层**（zIndex 写死 0f）且 Seekable 中间态是驻留态，上层 fadeIn 等于让返回目标页透出下层内容，对下层做 fadeOut 则透出窗口背景，任意 progress 均脏。定版形态：**返回 = 目标页（上层）不透明自左滑入覆盖静止原页，全程零 alpha 动画**——`targetFadeIn=false`、`initialFadeOut=false`（`ExitTransition.None`），跟手性由位移自身承担；predictive 与常规 Pop 同一覆盖语义，仅 settle 时长（110ms）与位移比例（18%）更短。Crossfade 仅允许用于内容等价的 Tab 平级切换，禁用于一切层级返回。

chrome 编排：顶部大标题**纯 fade 150ms**（无位移、无收展，尊重 2026-11-23「不做收缩/收展类退出动画」拍板）；底栏隐现由 72dp 全高滑改为 **fade + 12dp 位移 + `scaleIn(initialScale=0.96f)`**，`transformOrigin` 设底部居中（避免悬浮胶囊「凭空截断」），复用统一 spec，与内容同步且略早结束；Snackbar 换位纳入同一编排。

### 架构落点（四层）

1. **语义层（新增，纯 JVM 可测）**：`ui/nav/ShiguangNavMotion.kt` 提供 `resolve(from, to, isPop, isPredictiveBack) → TransitionSpec`（类型 + 时长 + 曲线 + 位移比例 + predictive 收尾）。把「这次该播什么」从散落的 lambda 抽成可单测决策表，方向由语义显式给出，不再让 Navigation 猜；`isPredictiveBack` 维度专供 2.10 手势返回分支分派。**不产出 zIndex**——层级由「位移恒由 target 执行」的动效配合法解决。
2. **令牌层**：扩充 `StMotion`（`navTabFadeMs` / `navPushMs` / `navPushSlideFraction` / `navChromeShiftDp` / `navPredictiveSettleMs`），并新增 `emphasizedDecelerate` 控制点（与既有 `fastOutSlowIn` 并列供 A/B）。改值顺序：ui-design §3.3 → `StTokens.kt` → `StTokensValueTest` 对拍。
3. **编排层**：`ShiguangNavHost` 四个 transition lambda 改消费 `ShiguangNavMotion`（Push/Pop 位移均给 target，不设 zIndex）；新增 `predictivePopExitTransition`（带 `swipeEdge`、以 `initialState` 取 from、纯连续无 delay）/ `predictivePopEnterTransition` 的 NavHost 级分派（destination 级 internal 不可配）；`navigateTab` 去掉 pop 误判、打显式语义标记；`ShiguangAppShell` 标题/底栏/Snackbar 消费同一 spec。
4. **验证层**：`NavMotionSpecTest` 纯 JVM 矩阵（Tab↔Tab→Crossfade / Tab→子页→push target 位移 / 子页→返回→pop target 位移镜像 / 方向不随驻留翻转 / predictive 分支分派）+ `StTokensValueTest` 令牌对拍。真机仅最终验收位。

### 无障碍降级

**系统动画缩放（时长维度）由 Compose 自动处理，不重复实现**：Android 把 `Settings.Global.ANIMATOR_DURATION_SCALE` 实时映射到 Compose 的 `MotionDurationScale`（recomposer context），缩放为 0 时 `Animatable` / `animate*AsState` / `AnimatedVisibility` / `Transition` 全部在首帧 snap 到终态——包括本方案的 fade/slide/tween 都自动生效。**因此不写 `ContentObserver` 监听、不写自定义 `rememberAnimatorDurationScale`**——那是重复实现系统已有机制，且无法覆盖 spring/fling（fling 固定 scale=1）。

**但 reduced motion 的形态维度需要自己的 flag**：系统缩放只把时长压到 0（内容直接 cut），而前庭敏感用户的设计诉求是「去掉位移/缩放、保留或替换淡变」。故在 `ShiguangTheme` 提供 `LocalReducedMotion`（CompositionLocal，Android 侧用 `Settings.Global.getFloat(...) == 0f` + `ContentObserver` 监听，变化实时刷新该 flag），`ShiguangNavMotion.resolve` 读取它：reduced motion 下 Tab 仍走短淡变（时长已被系统压 0，实际瞬切）、Push/Pop 去掉 30% 位移仅保留原地淡变。这样既零重复监听系统机制，又满足形态降级设计。

## 美学与人机交互评估

六维评估结论：**方向正确，经三轮收敛后落地**——第一轮（美学/HCI）四处，第二轮（Compose 底层核实）四处，第三轮（API 落地防坑）三处。

| 维度 | 判断 | 要点 |
|---|---|---|
| 心智模型契合 | 强 | Tab 零位移 / 子页有位移看似不一致，实为语义一致；一致性指「相同语义行为一致」，非「所有动画看起来一样」 |
| 感知舒适度 | 强（最大收益） | 消除双重运动矢量与尾部急停这两个前庭/悬置感主因 |
| 效率与频率成本 | 需收敛 | 原拟 Tab 用 fadeThrough 约 300ms 仪式感偏重；Tab 是高频操作，累积成「碍事」。收敛为 120ms Crossfade |
| 编排与层次 | 强（第三轮修正） | 位移恒由 target 页执行（Push 新页 / Pop 上一页），顺应「进入页恒在顶层」渲染序，零 zIndex 调试；chrome 比内容略早结束，主次分明 |
| 无障碍与包容 | 强（第三轮修正） | 时长维度由 Compose `MotionDurationScale` 自动 snap（不重复造 ContentObserver）；形态维度用 `LocalReducedMotion` flag 去位移/缩放 |
| 产品气质契合 | 强 | 产品内核「反压迫、减震、零负罪感」；当前整屏推动有攻击性、抢注意力，克制淡变才是「系统是盟友」 |

**三轮收敛合计十一处**，均已并入上文方案：

- 第一轮（美学/HCI）：Tab 120ms Crossfade / 位移只给新页 / 补系统动画缩放降级 / 验收增返回手势专测。
- 第二轮（Compose 底层核实，2026-11-23）：① 纠正「退出页在 z 序上方」的错误认知——默认进入页在上，真实 z 序风险在 Pop；② Tab 放弃 fadeThrough 改 Crossfade，避免短时拆分闪屏与旧页盖新页；③ Predictive Back 走独立 `predictivePopExitTransition` 分支（页面级 pop 转场在手势路径不生效、默认 `scaleOut(0.7)` 无 fade），收尾压缩 100–120ms 不叠加二次位移；④ 无障碍缩放关时严格 0ms 瞬切。另：曲线 `emphasizedDecelerate` 与底栏 `scaleIn(0.96)` 纳入，前者真机 A/B 后定稿。
- 第三轮（API 落地防坑，2026-11-23）：① **推翻第二轮「显式 zIndex」设想**——NavHost 公开 API 无 zIndex 参数（`ContentTransform.targetContentZIndex` 被内部写死 0f、Enter/ExitTransition 不带 zIndex），改「动效配合法」位移恒由 target 执行；② Predictive 转场带 `swipeEdge`、以 `initialState.destination` 取 from、Seekable 按 progress 驱动故严禁 `delayMillis`；③ 无障碍时长维度由 Compose `MotionDurationScale` 自动 snap（不写 ContentObserver 重复实现），仅保留 `LocalReducedMotion` flag 做形态降级。

## 落地清单

实施顺序遵循「规范先行 → 令牌 → 纯逻辑与测试 → 接线 → 验证」：

1. 改写 ui-design §3.3 动效表（纠正残留归因、三类语义、新参数）。
2. 扩充 `StMotion` 令牌（含 `emphasizedDecelerate` 与 `navPredictiveSettleMs`）+ `StTokensValueTest` 对拍。
3. 新增 `ShiguangNavMotion` 语义层纯函数（含 `isPredictiveBack` 维度）+ `NavMotionSpecTest` 矩阵（先写测试）。
4. `ShiguangNavHost` 四转场 lambda 与 `navigateTab` 接线 + Push/Pop 位移均给 target（不设 zIndex）+ `predictivePopExit/EnterTransition` NavHost 级分派（带 swipeEdge、initialState 取 from、无 delayMillis）。
5. `ShiguangAppShell` 标题/底栏（`scaleIn 0.96` + 底部 transformOrigin）/Snackbar 编排 + `LocalReducedMotion` 形态降级（时长由系统 MotionDurationScale 自动处理）。
6. `toolbox run build-apk` + JVM 测试全绿 + `toolbox run docs-lint` + 真机最终走查（Tab Crossfade / push-pop target 位移 / 返回 / 底栏隐现 / 返回手势 predictive 专测 / reduced motion 开关 / 曲线 A/B 定稿）。

## 风险与边界

- **Crossfade 半透明叠加（2026-12-28 真机确认失败并系统性收口）**：原 Tab 120ms 同时淡入淡出，两页前景短暂半透明共存；虽同色背景（`#141218`）且大标题已抽离 Shell，但「设置→日程」实测见旧页内容残影。实证：`scripts/agent-tools/transition-frames.py` 以 `animator_duration_scale=10` 慢放抓中间帧，Crossfade 中间帧墨量 0.1204 > 两页各自 0.0575/0.0773（双页前景叠加），顺序淡变版降至 0.0081（零重叠）。回改=Tab 改顺序淡变（旧页 0–60ms 先淡出、新页 60–120ms 后淡入），顶栏同步顺序淡变且时长对齐 `navTabFadeMs`（150→120）消 chrome 错位；总时长 120ms 与零位移不变，同色背景恒定故无闪屏。系统性收口：`NavTransitionSpec.overlapGuard()` 把「前景零叠影」形式化为四选一不变量（`NavMotionSpecTest` 160 组全组合 + 反例钉）、`ShellRouteFamily` 收口归族并与顶栏表联合对拍（`ShellRouteFamilySpecTest`）；ADR 见 decisions.md「系统性收口轮」。
- **target 位移的语义正确性**：Push/Pop 位移恒由 target 执行，须靠 `NavMotionSpecTest` 覆盖 Push/Pop 两向，防方向镜像写反。
- **Predictive Back 分派表维护成本**：2.10 的 predictive transition 只能在 NavHost 级配置，新增页面须同步更新分派表——这是库限制（destination 级字段 internal 未开放），非本方案引入；分派逻辑与页面自行声明共用 `ShiguangNavMotion` 同一份规则防漂移。
- **Predictive 转场的连续性**：Seekable 由手势 progress 驱动，任何 `delayMillis` 都会造成「先不动后跳变」的不跟手——只写纯连续位移（2026-11-23 拍板后 fade 已整体移除，见 §2.10 覆盖式零 alpha），并在真机慢速手势下专测。
- **曲线手感**：`emphasizedDecelerate` 起步陡（5% 时间走 70%），对已嫌动画晃的用户需真机 A/B，与 `fastOutSlowIn` 二选一后定稿。
- **不动范围**：`GestureBlock` 长按/融化、`Dashboard` 安全线等微动画参数符合规格，本次不碰，避免范围蠕变。
- **收益重心**：工作量集中在语义层与测试矩阵，不在 UI 接线——把动效决策变成可测纯逻辑，以后调手感只改一处决策表。
