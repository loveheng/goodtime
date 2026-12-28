---
dev-loop: devlog
format: v1
epic: misc
total-merged: 1
last-merge: 2026-10-10
---

（散修/小改动按行追加；≥5 条自动归并进 memory.md）
- [2026-11-14] [变更]: 日程页头部 overflow 修复（真机调试桥基线截图发现，74/82/177/66/78px 多处）：① 日期头部行两段式拆分——导航+工具行（‹前一天/后一天›/回到现在/⚠，TextButton compact）独占一行，日期标题+今日核心项独占一行完整显示（363dp 逻辑宽下一行 7 项物理放不下，语义零损失）② _Dashboard 仪表盘行去 Spacer 全行紧凑+电量三档 compact（30dp 约束）+徽章 Flexible ellipsis（§3.1 三段并列无 spacer 语义）③ 今日核心卡按钮行提示文本 Expanded ellipsis。基线 schedule 三组已重采（溢出现状不入库）
- [2026-11-14] [验证]: toolbox run arch-guard → 6/6 过；flutter analyze → No issues；UI 流程测试 14/14 绿；golden 155/155 绿；真机重采 schedule S1/S2/S3 三组目检溢出黄纹全消（283KB/108KB/185KB，基线 manifest 已增量更新）
- [2026-11-24] [变更]: app-debug-bridge 0.5.2→0.5.5 接入：DebugActions 注入 backDispatcherProvider（Compose 浮层优先消费 back）+ ComposeSemanticsWalker 投影 checked/toggleState（0.5.5 硬过滤锚点）+ 抽出 DebugBridgeNavContract 统一采集页名归一并新增 testDebug JVM 契约测试 4 例；build-apk 版本守卫自动 bump 44074→44075
- [2026-11-24] [验证]: toolbox run arch-guard → 8 条过；./gradlew test → 1165/1165 绿（含新增 4 例契约测试）；toolbox run build-apk → debug APK 构建完成 sha256=8936726b3ce73636a447972373c3b7d95d1ebbb8def749ee778875985a8e19b2
- [2026-11-24] [覆盖率盘点]: 像素基线 58/84 状态组、25/30 UI 单元；缺口 scan/global_action_sheet/app_shell/quick_note_fab/reject_panel；真机走查 5 套脚本 76 断言点
- [2026-11-24] [覆盖率盘点]: 补缺后页面自动化 30/30（100%）：新增 scripts/agent-tools/walkthrough-pages.py 单脚本覆盖此前 15 个无独立脚本的 UI 单元（含 navigate 带参 plan 三页 + reject_panel/scan 等）；--self-test 零真机核对 15 页 30 锚点全绿；真机验收仍为最后一道。
- [2026-11-24] [变更]: 新增页面自动化补缺走查脚本 walkthrough-pages.py：覆盖 15 页（app_shell/quick_note_fab/global_action_sheet/action_pass_bar/设置三子页/mcp_settings/plan 三页/scan/reject_panel/onboarding/app_gate），快照还原+播种即清+两段确认只取消不执行；--self-test 零真机锚点核对，已登记 toolbox
- [2026-11-24] [验证]: python3 -m py_compile → OK；toolbox run walkthrough-pages --self-test → OK（15 页/30 锚点/0 问题）；toolbox run walkthrough-pages --json → OK；arch-guard → 8 条过（本轮纯 py 脚本，JVM 单测 1165/1165 未受影响）；真机走查未跑（按规约仅最终验收位）
- [2026-12-28] [变更]: 设置页暗色改造·深色表面体系整体重建（settings-dark-surface，用户拍板结构性方向）：ui-design §1.2 扩「深色表面阶梯」八 token 表（surfaceBg #141218/surfaceCard #1D1B22/surfaceSheet #242129 三级 ΔL*≥4 + textBody/textMuted 收编消双轨 + outlineSoft #4A4550 + errorSoft #CF6679 + brandBright #7986CB 品牌提亮档仅深色）；StColorsPalette 双面板增八字段（LIGHT 占位 M3 基线不启用）+ StTokensValueTest 逐值对拍；ShiguangTheme darkColorScheme 全槽位接线（M3 组件默认消费槽位=全 app 页面零改动继承）+ LocalContentColor 改 scheme.onSurface 单源（浅深统一）；#141218 硬编码收敛单一出处。ADR=context/decisions.md「暗色表面体系」节（S2 六信号 #2/#4 命中）
- [2026-12-28] [验证]: toolbox run docs-lint → 过；toolbox run arch-guard → 8 条过；./gradlew test → BUILD SUCCESSFUL（含 StTokensValueTest 表面阶梯八值对拍全绿；:app 双 flavor 单测过）。首轮编译红=LHight surfaceSheet 漏 0x 前缀，已修重跑绿
- [2026-12-28] [变更·跨仓]: goodTools 清单 MCP_SERVER 从 <permission> 定义降为 <uses-permission> 引用（/home/zzh/app/goodTools，git 仓未提交）——消双声明方 INSTALL_FAILED_DUPLICATE_PERMISSION，使 goodTools/goodhub 宿主/拾光三 app 同签名共存（权限声明方收敛归拾光单源，契约「声明方=服务提供方」正解）。设备实证 sourcePackage=app.shiguang.shiguang 唯一声明
- [2026-12-28] [验证·真机]: PLQ110 三 app 共存装齐（拾光 release 44079 同 goodtools-release.jks 签名）；强制暗色走查设置页全过——卡片阶梯 #141218→#1D1B22→#242129 三级可辨、外观三档选中态 brandBright #7986CB+白字+✓ 清晰、TimePicker 弹层 surfaceSheet 浮档、下半页应用更新/数据出口/关于阶梯全线、Switch 关闭态轮廓可辨；Binder 复验=拾光 .ShiguangMcpBinderService 注册 action+signature 护门、宿主 queriesIntents 见 action、权限唯一声明方收敛。ADR 收敛条件未触发（阶梯/色相真机可接受，无需回炉 token）
- [2026-12-28] [变更]: 修「协同日程页退出切其他页有残影」——真因=壳层顶栏 AnimatedContent 写死顺序淡变 120ms（60+60）只对 Tab↔Tab（内容零位移）成立；协同日程页等子路由走 PUSH/POP（内容 30% 位移滑入覆盖 220ms），顶栏若仍 120ms 则时长与语义双重错位→旧标题在内容已就位后残留半透明残像（真机实证 f04 帧顶栏「协同日程」淡影）。12-28 早间只修了 Tab 路径，跨族 PUSH/POP 顶栏叠印漏网。修复=顶栏淡变时序跟随内容转场语义：ShiguangAppShell topBar AnimatedContent transitionSpec 按目标路由 ShellTopBarKind 分派（TAB=顺序淡变 120ms / BACK·CLOSE=顺序淡变 220ms 110+110 与内容 navPushMs 同窗）；两档均顺序淡变（半程淡出+半程淡入，两标题前景零时间重叠不叠印——同时淡变致交叉淡化共存，12-28 已实证否）。语义层收口=ShiguangNavMotion.topBarFadeMs(isTabLevel) 纯函数 + NavMotionSpecTest 回归钉（撤改即红）；规范回写 ui-design §3.3 chrome 段。判据用既有 ShellTopBarKind（resolve 已暴露），禁反查表/自造方向判定
- [2026-12-28] [验证]: toolbox run docs-lint → 过；arch-guard → 8 条过；./gradlew test → BUILD SUCCESSFUL（含新增 topBarFadeMs 回归钉）；真机走查=PLQ110 装 debug 44085，animator_duration_scale=10 慢放抓「协同日程→日程」转场中间帧——修复前 f04 帧顶栏「协同日程」半透明残像，修复后 f04/f06/f08/f10 帧顶栏单页清晰无叠印，残影消除；动画缩放已还原
