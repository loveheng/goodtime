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
| 平级切换 Tab | 底部三 Tab | **覆盖式零 alpha（新页不透明自右滑入盖住旧页，旧页原地静止，两页均不做 fade）**，短距位移 | 总 240ms（2026-12-28 五次拍板 160→240 修「像瞬切/闪一下」）、位移 30% 屏宽（与 Push 同档）；任意帧仅一页可见，前景零叠印从机制上根除「设置→日程」残影（2026-12-28 二次拍板，见 §风险） |
| 层级下钻 Push/Pop | 子路由 `navigate()` / `popBackStack()` | **位移恒由 target 页执行**（顺应进入页在顶层）：Push=新页自右滑入 + 旧页原地微暗淡出；Pop=上一页自左滑入覆盖当前页 + 当前页原地淡出。不碰 zIndex | 220ms，曲线 `navDecelerate = Cubic(0.2,0.6,0.3,1)`（2026-12-28 四次拍板定稿），位移约 30% 屏宽 |
| 浮层 Overlay | sheet / dialog | 保持系统内建，不与页面转场并发 | 系统默认 |

> 曲线定稿（2026-12-28 四次拍板，真机 A/B 收敛）：统一用 `navDecelerate = Cubic(0.2,0.6,0.3,1)`。三次拍板曾用 `emphasizedDecelerate = Cubic(0.05,0.7,0.1,1)`（起点斜率 14，5% 时间走 70%）→ 用户报「生硬」；改 `fastOutSlowIn = Cubic(0.4,0,0.2,1)`（起点斜率 0，点击瞬间不动）→ 用户报「设置→日程有延迟」。`navDecelerate` 起点斜率 3（点击即跟手、不突兀）+ 尾部 (0.3,1) 缓停，时间 11% 走 33%、31% 走 72%、65% 走 95%，取两者之间；Tab 时长四次拍板 200→160ms，五次拍板（模拟器慢放抓帧证实 22%/160ms 前 50ms 即滑完 72% 行程、肉眼看像瞬切）再把行程 0.22→0.30f、时长 160→240ms 让滑入可见，顶栏同步 240ms。**否决「新页淡入柔化硬边界」**：任意新页 alpha<1 都会透出底层静止旧页制造残影（与二次拍板刚根除的缺陷同源），柔化只走时长+曲线，保住 `TARGET_COVER` 前景零叠印不变量。

**Predictive Back 独立分支（2.10.2 必须处理）**：Manifest 已开 `enableOnBackInvokedCallback="true"`。navigation-compose 2.10 的手势返回走 `inPredictiveBack` 分支，调用 `predictivePopExitTransition`，**页面级 `popExitTransition` 不会被调用**，默认动画是 `scaleOut(0.7f)` 且无 fade（「缩到 70% 后凭空消失」）——这才是「两段式/不跟手」的真正机制，而非简单的动画叠加。且 `predictivePopEnter/ExitTransition` 只能在 `NavHost` 级配置（destination 级字段是 internal 未开放）。

落地细节：`predictivePopExitTransition` 的接收者是 `AnimatedContentTransitionScope<NavBackStackEntry>`，**带 `swipeEdge: Int` 参数**；分派时 `initialState.destination` = 正被滑出的当前页（from），`targetState.destination` = 退回目标（to）。该转场随手势 progress 由 `SeekableTransitionState` 实时驱动——**严禁写 `delayMillis`**（手势 10% 时不动、30% 突然跳变，制造新的不跟手）。语义层增加「是否系统手势返回」维度，`ShiguangNavHost` 显式传入并按 from 路由分派；新增页面须同步更新分派表。

**Predictive 分支形态定版（2026-11-23 用户拍板：覆盖式零 alpha）**：初始方案的「纯连续 fade + 短距位移」真机自测发现进入页半透明透底，底层复核为结构错误——NavHost 内**进入页恒在上层**（zIndex 写死 0f）且 Seekable 中间态是驻留态，上层 fadeIn 等于让返回目标页透出下层内容，对下层做 fadeOut 则透出窗口背景，任意 progress 均脏。定版形态：**返回 = 目标页（上层）不透明自左滑入覆盖静止原页，全程零 alpha 动画**——`targetFadeIn=false`、`initialFadeOut=false`（`ExitTransition.None`），跟手性由位移自身承担；predictive 与常规 Pop 同一覆盖语义，仅 settle 时长（110ms）与位移比例（18%）更短。Crossfade 仅允许用于内容等价的 Tab 平级切换，禁用于一切层级返回。

chrome 编排：顶部大标题**顺序淡变时长跟随内容转场语义**（Tab 240ms / 层级 220ms，无位移、无收展，尊重 2026-11-23「不做收缩/收展类退出动画」拍板）；底栏隐现由 72dp 全高滑改为 **fade + 12dp 位移 + `scaleIn(initialScale=0.96f)`**，`transformOrigin` 设底部居中（避免悬浮胶囊「凭空截断」），复用统一 spec，与内容同步且略早结束；Snackbar 换位纳入同一编排。

### 架构落点（四层）

1. **语义层（新增，纯 JVM 可测）**：`ui/nav/ShiguangNavMotion.kt` 提供 `resolve(from, to, isPop, isPredictiveBack) → TransitionSpec`（类型 + 时长 + 曲线 + 位移比例 + predictive 收尾）。把「这次该播什么」从散落的 lambda 抽成可单测决策表，方向由语义显式给出，不再让 Navigation 猜；`isPredictiveBack` 维度专供 2.10 手势返回分支分派。**不产出 zIndex**——层级由「位移恒由 target 执行」的动效配合法解决。
2. **令牌层**：扩充 `StMotion`（`navTabFadeMs` / `navPushMs` / `navPushSlideFraction` / `navChromeShiftDp` / `navPredictiveSettleMs`），并新增 `emphasizedDecelerate` 控制点（与既有 `fastOutSlowIn` 并列供 A/B）。改值顺序：ui-design §3.3 → `StTokens.kt` → `StTokensValueTest` 对拍。
3. **编排层**：`ShiguangNavHost` 四个 transition lambda 改消费 `ShiguangNavMotion`（Push/Pop 位移均给 target，不设 zIndex）；新增 `predictivePopExitTransition`（带 `swipeEdge`、以 `initialState` 取 from、纯连续无 delay）/ `predictivePopEnterTransition` 的 NavHost 级分派（destination 级 internal 不可配）；`navigateTab` 去掉 pop 误判、打显式语义标记；`ShiguangAppShell` 标题/底栏/Snackbar 消费同一 spec。
4. **验证层**：`NavMotionSpecTest` 纯 JVM 矩阵（Tab↔Tab→覆盖式零 alpha / Tab→子页→push target 位移 / 子页→返回→pop target 位移镜像 / 方向不随驻留翻转 / predictive 分支分派）+ `StTokensValueTest` 令牌对拍。真机仅最终验收位。

### 无障碍降级

**系统动画缩放（时长维度）由 Compose 自动处理，不重复实现**：Android 把 `Settings.Global.ANIMATOR_DURATION_SCALE` 实时映射到 Compose 的 `MotionDurationScale`（recomposer context），缩放为 0 时 `Animatable` / `animate*AsState` / `AnimatedVisibility` / `Transition` 全部在首帧 snap 到终态——包括本方案的 fade/slide/tween 都自动生效。**因此不写 `ContentObserver` 监听、不写自定义 `rememberAnimatorDurationScale`**——那是重复实现系统已有机制，且无法覆盖 spring/fling（fling 固定 scale=1）。

**但 reduced motion 的形态维度需要自己的 flag**：系统缩放只把时长压到 0（内容直接 cut），而前庭敏感用户的设计诉求是「去掉位移/缩放、保留或替换淡变」。故在 `ShiguangTheme` 提供 `LocalReducedMotion`（CompositionLocal，Android 侧用 `Settings.Global.getFloat(...) == 0f` + `ContentObserver` 监听，变化实时刷新该 flag），`ShiguangNavMotion.resolve` 读取它：reduced motion 下 Tab 覆盖式去位移保淡变（时长已被系统压 0，实际瞬切）、Push/Pop 去掉 30% 位移仅保留原地淡变。这样既零重复监听系统机制，又满足形态降级设计。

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

- **Tab 转场残影三次归因与最终定版（2026-12-28 全天三轮，用户拍板覆盖式）**：① 晨间「Crossfade 同时淡入淡出」真机实证失败——两页前景短暂半透明共存，`transition-frames.py` 慢放抓中间帧墨量 0.1204 > 两页各自 0.0575/0.0773（双页前景叠加）；② 午间改「顺序淡变」（旧页 0–60ms 淡出、新页 60–120ms 淡入）深色模式实证有效（墨量降至 0.0081）；③ 晚间用户复报浅色模式残影——真机连拍 c12/c14/c15 帧双页文字叠印，根因=浅色卡片 `#ECEFF1` 对背景 `#FEF7FF` 仅 ΔL≈3.7 低对比度下，每页各 60ms 半透明期的卡片轮廓肉眼可察，「零时间重叠」数学成立≠视觉无残影。**最终定版=覆盖式零 alpha**：新页不透明自右滑入 22% 屏宽盖住旧页、旧页原地静止，两页均不做 fade——任意帧仅一页可见，前景零叠印从机制上根除，与 Push/Pop 同保障机制（`TARGET_COVER`）。`overlapGuard()` 不变量同步收口为三选一（`TARGET_COVER`/`ZERO_ALPHA_COVER`/`SNAP`），`SEQUENTIAL_FADE` 判据退役；反例钉双历史缺陷（同时淡变与顺序淡变均判 `NONE`）。顶栏时长同步 160ms（`navTitleFadeMs` 120→160，与内容 `navTabCoverMs` 同窗）。ADR 见 decisions.md「系统性收口轮」二次拍板。**（后经三次～五次拍板迭代：曲线定稿 `navDecelerate`、行程 0.22→0.30f、时长 160→240ms——现行参数以 §三类语义表与 `StMotion` 令牌为准，本段仅留二次拍板时的归因记录）**
- **target 位移的语义正确性**：Push/Pop 位移恒由 target 执行，须靠 `NavMotionSpecTest` 覆盖 Push/Pop 两向，防方向镜像写反。
- **Predictive Back 分派表维护成本**：2.10 的 predictive transition 只能在 NavHost 级配置，新增页面须同步更新分派表——这是库限制（destination 级字段 internal 未开放），非本方案引入；分派逻辑与页面自行声明共用 `ShiguangNavMotion` 同一份规则防漂移。
- **Predictive 转场的连续性**：Seekable 由手势 progress 驱动，任何 `delayMillis` 都会造成「先不动后跳变」的不跟手——只写纯连续位移（2026-11-23 拍板后 fade 已整体移除，见 §2.10 覆盖式零 alpha），并在真机慢速手势下专测。
- **曲线手感（2026-12-28 四次拍板定稿）**：真机 A/B 两极端均否——`emphasizedDecelerate` 起点斜率 14 报「生硬」、`fastOutSlowIn` 起点斜率 0 报「延迟」；定稿 `navDecelerate = Cubic(0.2,0.6,0.3,1)`（起点斜率 3 点击即跟手、尾部缓停）。否决「新页淡入柔化硬边界」方案（alpha<1 透出底层旧页=残影，与二次拍板刚根除缺陷同源）——柔化只走时长+曲线，保住 `TARGET_COVER` 零叠印不变量。
- **滑入可见性（2026-12-28 五次拍板，修「像瞬切/闪一下」）**：模拟器慢放抓帧证实 22% 位移/160ms 下前 50ms 即滑完 72% 行程，浅色背景边界低对比 → 肉眼只捕捉到「闪一下」、滑入过程不可见。只调「量」不动曲线：Tab 行程 0.22→0.30f（与 Push 同档）、时长 160→240ms、顶栏同步 240ms，让覆盖式滑入可被眼睛看见；曲线 `navDecelerate`、零 alpha 覆盖、旧页静止均不变，仍保住 `TARGET_COVER` 零叠印不变量。
- **navigateTab 栈策略与 pop 误判残影（2026-12-29 七次拍板，修「设置→日程」残影真因）**：§根因诊断 #2 记载的「push/pop 方向摇摆」当时只修了转场方向分派（`isPop` 显式给出），**栈策略本身未动**——`popUpTo(start){saveState=true}+restoreState=true` 仍使 Navigation 2.10.2 把 Tab 切换判为 pop（诊断日志实证 `pop=true`），pop 路径下 NavHost 对恢复态旧栈条目的转场判定异常 → 内容区双页淡化叠印（真机 10x 慢放 p09–p14 六帧渐变实证；顶栏清晰=残影只在内容区）。**定版=单栈 + `launchSingleTop`**：Tab 切换恒为纯 push、自定义转场必生效、栈顶幂等（六次拍板 onPress 双触发依赖此语义）；三栈模式因 `NavOptions` 2.10.2 无栈 id API 不可行。代价（已接受）：Tab 内子路由驻留栈中，切 Tab 再回来返回键先退子路由（与主流单栈 Tab 实现一致，子路由状态由各自 ViewModel 承载）。复验=诊断日志 `pop=false` + 慢放连拍新页覆盖式滑入无叠印。
- **不动范围**：`GestureBlock` 长按/融化、`Dashboard` 安全线等微动画参数符合规格，本次不碰，避免范围蠕变。
- **收益重心**：工作量集中在语义层与测试矩阵，不在 UI 接线——把动效决策变成可测纯逻辑，以后调手感只改一处决策表。
