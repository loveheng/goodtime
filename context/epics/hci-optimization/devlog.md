---
dev-loop: devlog
format: v1
epic: hci-optimization
total-merged: 0
---

（裁决/落稿轮按行追加；≥5 条自动归并进 memory.md）
- [2026-11-23] [变更]: 新建 epic hci-optimization（人机交互体验优化）——承载页面切换动效重构。用户反馈「动画不舒服」→ 盘点确认根因=一套整屏滑动动画硬套所有导航（平级 Tab 误用层级空间语义 + push/pop 方向摇摆 + 视差双重运动 + easeOut 尾部急停）→ 否决参数小改，出整体方案（语义分层 Tab/Push/Overlay）→ 美学与 HCI 六维评估后收敛四处调整（Tab 降为 120–150ms 纯淡入 / 位移只给新页 / 补系统动画缩放降级 / 返回手势专测）。设计文档 docs/design/navigation-motion-redesign.md，ADR 落 context/decisions.md，拍板台账留痕 schedule-app §11
- [2026-11-23] [变更]: 二次评估核实轮（用户提三处 Compose 底层隐患）——查官方文档+2.10 源码级实践逐条核实：①用户「退出页 z 序在上」断言纠正为「进入页默认在上、Pop 错层」→ zIndex 主要为 Pop 服务 ②Tab 弃 fadeThrough 改 120ms Crossfade（避闪屏与旧页盖新页）③Predictive Back 比预期严重——2.10 手势路径走 predictivePopExitTransition、页面级 pop 转场不生效、默认 scaleOut(0.7) 无 fade 且只能 NavHost 级配 → 语义层加 isPredictiveBack 维度+宿主分派 ④曲线 emphasizedDecelerate(0.05,0.7,0.1,1) 数值核实正确纳入真机 A/B ⑤无障碍缩放关时严格 0ms 瞬切。方案文档+todos+ADR 同步回写，docs-lint 复验
- [2026-11-23] [变更]: 三次评估核实轮（API 落地防坑）——①**推翻上轮 zIndex 方案**：NavHost 公开 API 无 zIndex 参数（ContentTransform.targetContentZIndex 内部写死 0f、Enter/ExitTransition 不带 zIndex），改「动效配合法」位移恒由 target 执行（Push 新页自右/Pop 上一页自左，即 M3 SharedAxisX），免 zIndex 竞态 ②Predictive 作用域确认：带 swipeEdge、initialState.destination 取 from、Seekable 按 progress 驱动故严禁 delayMillis ③**推翻无障碍 ContentObserver 方案**：Compose MotionDurationScale 已实时跟随系统缩放在 0 时自动 snap，自写监听重复造轮子；仅 LocalReducedMotion flag 用于形态降级（去位移/缩放保淡变）。三轮合计十一处收敛，方案+todos+ADR+memory 同步，docs-lint 复验
- [2026-11-23] [变更]: 动效重构实施方案落地：ui-design §3.3 规范先行改写（三类语义+纠正残留归因）；StMotion 扩充 11 令牌+emphasizedDecelerate + 对拍测试；新增 ShiguangNavMotion 纯语义决策层（resolveKind/resolve/isTabRoute）+ NavMotionSpecTest 7 用例矩阵；ShiguangNavHost 四转场+双 predictive lambda 全接语义层（位移恒由 target 执行、不设 zIndex）；ShiguangTheme 加 LocalReducedMotion（ContentObserver 仅管形态）；ShiguangAppShell chrome 编排（标题纯 fade150/底栏 fade+12dp+scaleIn0.96 底部 origin）
- [2026-11-23] [验证]: NavMotionSpecTest+tokens 全绿（4s）；全量 testProdDebugUnitTest 202 测 201 过 1 flaky（NowNextSpecTest 单独重跑过）；compileProdDebugKotlin ✓；toolbox run build-apk ✓（82M APK）；toolbox run docs-lint ✓
- [2026-11-23] [变更]: 真机最终验收：装 debug 包 44071，桥面驱动走查动效 6 项——Tab Crossfade / Push 子页 / predictive back 手势 / reduced-motion / 底栏隐现（环境受限）/ 曲线手感（emphasizedDecelerate 实机观感平滑）。逐帧 screencap 抓帧分析，predictive 预览态正确。设备设置已还原
- [2026-11-23] [验证]: 真机 3B161700Y0600000 debug 包 44071：Tab Crossfade 逐帧抓帧确认切换无残留；Push→协同日程子页标题隐藏正确；predictive back 抓到跟手预览态（底层日程显现+子页淡出+系统返回箭头）收尾干净无缩70%消失；reduced-motion（animator_duration_scale=0）Tab 瞬切正常已恢复为1；底栏隐现因今日页内容不足滚动未触发（环境限制，非实现问题）；设备设置已还原
- [2026-11-23] [变更]: 子任务：页面切换跳动根因修复——用户拍板 C 方案「壳层顶栏恒驻」。根因=转场外两处一帧内布局瞬变（isTopLevel 翻转的条件 statusBars padding 突变 + 顶栏 fade 后卸载帧 Scaffold padding 塌缩 64dp）。落地：新增 ShiguangTopBars（route→键/标题/导航钮语义纯数据表）+ 壳层 TopAppBar 恒驻按路由键 AnimatedContent 纯 fade 150ms（spec 与 entry 配对防转场帧 route 误解析）+ 删条件 statusBars padding + 16 个子路由页拆自带 TopAppBar（返回键壳层统一承载，原无返回键的 MCP/账号/协作族补齐；Update 保留 Close）；PlanDetail 排期/时间轴便签入口经 VM 事件通道（scheduleRequests/noteRequests）回页侧开 picker/sheet；测试 ShiguangTopBarsSpecTest（全路由对拍+语义分档+边界回落）；docs §11 拍板留痕+frontmatter 刷 11-24
- [2026-11-23] [验证]: toolbox run build-apk（arch-guard 8 条过 + assembleProdDebug 成功）+ :app:testProdDebugUnitTest（ShiguangTopBarsSpecTest/NavMotionSpecTest 过）+ docs-lint 过
