---
dev-loop: memory
format: v1
epic: misc
total-merged: 2
last-merge: 2026-12-30
---

# misc

- [2026-10-05] M1「行走骨架」已转正为 epic `m1`（挂载 docs/design/functional-spec.md，进度与断点随迁）。

## 已完成工作
- [2026-10-07] 设置页 MCP「访问令牌」行补复制按钮（复用「复制/已复制」既有文案）；新增 test/ui_settings_token_test.dart；136/136 绿。
- [2026-10-08] UX 三批修缮+结构拆分（§11 台账三行留痕）：一批六项（时间轴回到现在钮/融化附撤销/打卡附撤销 RestoreBlockCommand op=restore_block human-only/AI 建议双钮 ✓采纳✕忽略/周视图列头去前导零/清单空态记一笔 showQuickNoteSheet）；二批结构拆分（设置页目录化拆 Rhythm/Exceptions/Prefs/Mcp 四子页 984→402 行；PlanBackgroundPage、PlanFactsPage 整区迁出；详情页查看/编辑态分离 1003→449 行；R2 违规顺带清零）；三批六项（换乘抽屉显式挑候选/否决原因框 RejectBlockCommand.reason/确认卡滚动坍缩 44dp 胶囊/MCP 未连接卡迁 MCP 子页/放工静默视图补明日概要/清单搜索标题过滤含冷藏池）。终态 165/165 + arch-guard 6/6 + docs-lint 通过。
- [2026-10-08] 设置入口迁底部第三 Tab（IA 变更，§11 台账行）：AppShell 底部「日程｜清单｜设置」三 Tab，SettingsPage 内嵌 Tab 页，AppBar 右上角设置钮退役；快记 FAB 两内容 Tab 常驻口径不变。
- [2026-10-10] shiguang MCP 桌面桥接入 ~/.atomcode/mcp.json（node stdio-bridge.mjs + SHIGUANG_URL/TOKEN，LAN 192.168.1.40:8765 直连为主、USB adb reverse 兜底）；「周日见面」计划 MCP 全链路排程实战首验通过（先读后排/呼吸律/和平条款/融化重建全流程；终态 13:00-15:30 河南博物院 · 15:45-17:30 紫荆山公园 · 18:00-19:30 鱼库烤鱼）。
- [2026-11-14] 日程页头部 overflow 修复（真机基线取证）：头部两段式拆分（导航工具行+日期标题行）、仪表盘行紧凑化、徽章/提示 ellipsis；真机基线重采三组，溢出黄纹全消。
- [2026-11-24] app-debug-bridge 0.5.5 接入（backDispatcherProvider/ComposeSemanticsWalker checked 投影/DebugBridgeNavContract 契约测试 4 例）；页面自动化补缺 walkthrough-pages.py（15 页 30 锚点，--self-test 零真机核对），补缺后自动化 30/30 页面全覆盖。
- [2026-12-28] settings-dark-surface 深色表面体系：ui-design §1.2 八 token 三级阶梯（ΔL*≥4）+ ShiguangTheme darkColorScheme 全槽接线，全 app 零改动继承；真机走查过，ADR 收敛条件未触发。
- [2026-12-28→12-29] Tab 切换残影七次拍板史诗收口（历次=覆盖式零 alpha→fastOutSlowIn→navDecelerate 曲线→30%/240ms→按下即切去 ripple→navigateTab 单栈策略）：真因=navigateTab popUpTo+restoreState 使 Nav 2.10.2 判为 pop 致转场异常；终态=单栈+launchSingleTop 纯 push；重叠不变量 overlapGuard() 三选一收口（SEQUENTIAL_FADE 退役）；真机/模拟器慢放连拍逐轮复验。
- [2026-12-29] MCP prompts 四流程实装（m1 挂账清零）：McpPromptFace 端口+NativePromptFace（playbook 六 SOP 同源装载）+prompts/list·get 分发+initialize 条件 capability+syncPlaybookPrompts 构建期同源。
- [2026-12-29] #3 系统日历只读投影五切片完工：CalendarProjectionProvider（TTL+静默降级+eventReader seam）→propose 校验硬墙并入（human+pinned confirmed）→get_schedule 搭载（水位线扣减）→拍板三分（非持久字段/按需权限/TTL 复用刷新面）→UI 灰底+📅 角标+权限按需申请。CalendarContract 真实 reader 列语义挂真机轮（UNCERTAIN）。

## 约定与拍板
- [2026-10-10] 计划攻略写法约定（拍板「维持设计不变，把 note 写好」）：块级不加备注字段；攻略写计划层——spec=敲定细节 / notes=启动第一步+【块名 @时间】要点分段（一段对一块）/ 长攻略挂背景条目带 applicable_dates；重复任务写稳定版，单次例外靠背景日期挂载。
- [2026-10-10] 块绑定说明实体拍板（§11 台账行）：说明=独立实体挂计划层、块按引用绑定、多块共享一条说明+块级单次覆盖（override）回落；解决块级无备注字段+重复任务每块复制两缺陷；落点四件（说明表或复用 backgrounds / 块模型 note_id 可空引用 / UI 块浮层展示 / MCP propose+adjust schema）待细化排期；过渡期走上一条 notes 首行约定，实现后迁移。待办已登记全局 todos（misc）。

## 踩坑与教训
- [UI 测试] FakeAsync 铁律复证：setUpUiTest（sqflite ffi 真实异步）必须放 setUp() 真实区，放 testWidgets 体内 Db.instance() 永久挂死（单测 10 分钟超时取证）；长 ListView 深位区块先 scrollUntilVisible 再断言。
- [MCP 运维] 桥 fetch failed 复现取证：手机端 ss 8765 监听正常、ping 通但 TCP 不通——`adb kill-server && adb start-server` 即恢复；先 curl 探活再重启，勿盲试。
- [MCP 排程] confirmed 块不能改 label，走融化重建；melted 残块仍占时段（见待办 bug②），重建前须先挪离目标窗口；呼吸律拒 120min 连排，段间留 ≥15min。

## 待办风险
- [2026-12-30 闭案] 疑似 bug② melted 挡 propose 碰撞——静态坐实（meltBlock 删行 vs adjustRemove/reflow 留行两套语义）并已修（ProposeHandler 墙过滤排除 melted/archived，对齐跨日 move 口径）；bug① move 仅 start_min 削时长=Dart 逐字语义陷阱，转全局 todos 遗留①实战复验。

## 断点
- [断点] 下一步：misc 无专属施工面：真机批五组验收项与 Q11/多人轨以 context/todos.md misc 节为台账（2026-12-30 清账后）；epic 面仅 recovery-restore 活跃（主菜=真机批）
