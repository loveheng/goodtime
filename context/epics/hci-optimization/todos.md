---
memo: todos
format: v3
epic: hci-optimization
---

# hci-optimization · 域内待办
- [ ] [2026-11-23] (文档) (层:L3) (重:中) 规范先行：改写 docs/project/ui-design.md §3.3 动效表——纠正「残留=半透明淡入致透出」错误归因，按 Tab/Push/Overlay 三类语义重写规格与参数 (src: 用户方案拍板, 2026-11-23)
- [ ] [2026-11-23] (功能) (层:L2) (重:中) StMotion 令牌扩充：新增 navTabFadeMs / navPushMs / navPushSlideFraction / navChromeShiftDp / navPredictiveSettleMs 语义令牌 + emphasizedDecelerate 控制点（与 fastOutSlowIn 并列 A/B）；先改 ui-design §3.3 再改 StTokens.kt (src: 方案架构落点 + Compose 底层核实轮)
- [ ] [2026-11-23] (测试) (层:L3) (重:中) StTokensValueTest 补新令牌逐值对拍断言（改常量不先改 SSOT 即红的回归钉） (src: 方案验证层)
- [ ] [2026-11-23] (功能) (层:L1) (重:重) 新增 ShiguangNavMotion 语义层纯函数：resolve(from, to, isPop, isPredictiveBack) → 转场类型+时长+曲线+位移比例+predictive 收尾（不产 zIndex——NavHost 无公开 zIndex API，层级靠 target 位移配合法）；消除 navigateTab 依赖 popUpTo+restoreState 造成的 push/pop 方向摇摆 (src: 方案核心落点 + 三轮核实)
- [ ] [2026-11-23] (测试) (层:L3) (重:重) 新增 NavMotionSpecTest 纯 JVM 矩阵：Tab↔Tab→Crossfade / Tab→子页→push target 位移 / 子页→返回→pop target 位移镜像 / 方向不随驻留历史翻转 / predictive 分支分派 (src: 项目规约「功能开发先补自动化测试」，测试先行)
- [ ] [2026-11-23] (功能) (层:L4) (重:重) ShiguangNavHost 四转场 lambda 改消费 ShiguangNavMotion：Push/Pop 位移恒由 target 执行（Push 新页自右 / Pop 上一页自左，顺应进入页在顶层、不设 zIndex）+ navigateTab 去 pop 误判打显式语义 (src: 第三轮核实——NavHost 无 zIndex API 的稳妥解)
- [ ] [2026-11-23] (功能) (层:L4) (重:重) Predictive Back 独立分支：NavHost 级传入 predictivePopExitTransition（带 swipeEdge、initialState.destination 取 from、严禁 delayMillis）+ predictivePopEnterTransition + 按 from 路由分派表（destination 级 internal 不可配，新增页须同步分派表）；形态 2026-11-23 拍板定版=覆盖式零 alpha（目标页不透明滑入覆盖静止原页，初始 fade 方案真机自测透底已废） (src: 2.10.2 实测机制 + 第三轮 API 核实)
- [ ] [2026-11-23] (功能) (层:L4) (重:中) ShiguangAppShell chrome 编排：标题纯 fade 无收展、底栏 fade+12dp+scaleIn(0.96)（transformOrigin 底部居中）、Snackbar 换位纳入同节奏 (src: 方案编排层 + HCI 核实)
- [ ] [2026-11-23] (功能) (层:L4) (重:中) 无障碍：时长维度不重复造轮子——Compose MotionDurationScale 已随系统 ANIMATOR_DURATION_SCALE 自动 snap（禁止自写 ContentObserver 监听时长）；仅形态维度在 ShiguangTheme 加 LocalReducedMotion（Android 侧 ContentObserver 仅服务于此 flag），resolve 读取后去位移/缩放保留淡变 (src: 第三轮核实——区分时长自动与形态 flag)
- [ ] [2026-11-23] (验证) (层:L4) (重:中) 验收：toolbox run build-apk + JVM 测试全绿 + toolbox run docs-lint + 真机最终走查（Tab Crossfade / push-pop target 位移 / 返回 / 底栏隐现 / 返回手势 predictive 慢速专测无跳变 / reduced motion 开关 / emphasizedDecelerate vs fastOutSlowIn 曲线 A/B 定稿） (src: 方案风险与验收)
