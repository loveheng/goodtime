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
