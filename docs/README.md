---
status: active
updated: 2026-12-30
---

# docs

工程文档索引（机制规范见全局 docs-spec skill）。

## design/

- [schedule-app.md](design/schedule-app.md) —— 拾光产品与架构设计（SSOT，2026-10-05 立项冻结稿）
- [functional-spec.md](design/functional-spec.md) —— 拾光功能设计施工蓝图（M1–M4 里程碑切片/页面功能清单/命令清单，零新机制，2026-10-05 冻结稿）
- [ui-pages.md](design/ui-pages.md) —— 拾光页面布局稿（信息架构/引导/今日页纵向结构/周月视图/三分区清单/块浮层/交互流/空态；视觉与文案规范零外引 project/ui-design.md，前身 ui-spec §1–§9 页面内容拆入）
- [golden-samples.md](design/golden-samples.md) —— 金样本评审循环固定输入集合（#4 云南七天=旅行模式双阶段全流程走查样本+实现差异备忘，2026-10-06）
- [fact-user-relay-draft.md](design/fact-user-relay-draft.md) —— 事实挂载草案（artifacts 契约/摄入管道/随行凭证 UI+多人轨用户/好友/盲中继，2026-10-07 七项拍板通过待施工，拍板留痕=schedule-app §11「事实挂载/事实摄入与凭证 UI」两行；多人轨另批）
- [background-context-draft.md](design/background-context-draft.md) —— 背景信息记录设计（软上下文 vs 硬事实分流判据/backgrounds 表模型/AI 消费双纪律；2026-10-07 定稿并已按此施工落地，拍板留痕=schedule-app §11「背景信息记录」行）
- [collab-schedule-draft.md](design/collab-schedule-draft.md) —— 协同日程设计（多人协同层：E2EE 盲中继身份与好友/密文信令中转/盲校验与树状方案包/BYOS 三层存储容灾；2026-10-08 九轮评审全闭环：鉴权/Plan A 账号+OPK/Ticket/双层 ACL+MSK 双层密钥+E2EE 三层密钥+十表 Schema 与接口清单+双模状态机（threshold/Consensus 三值投票/ADD_SLOT 上限 8/REOPEN 强通知）+HCI 交互补齐+客户端架构（Local-First 单向流/六页/下沉衔接 v5+Outbox）+八轮五补丁（seq_id 行锁/FreeMask 量化桶/X3DH 单主设备/落槌门禁/Outbox）+2026-10-24 对账修正（Plan A 落稿/好友双通道/落槌发起人独占/服务端=盲校验器），§12 五阶段契约先行施工序待开工）
- [collab-implementation.md](design/collab-implementation.md) —— 协同日程开发文档（设计稿的施工执行件：五阶段步骤表与验收线/Phase 0 契约冻结与十表 DDL/联调清单五项/单机 app 改造点汇总/里程碑甘特图，约 3 周单人量；2026-10-08 随九轮评审定稿）
- [native-migration.md](design/native-migration.md) —— 转原生 Android 评估与迁移施工蓝图（代码资产实测分层/成本与机会成本/风险登记 R1–R8/启动判据 C1–C4/方案档位 B0–B3/阶段 P0–P5 与决策门 G0–G2/UI 保真四道工序与七个已知丢失点；2026-11-11 拍板走 B3 全量迁移）
- [navigation-motion-redesign.md](design/navigation-motion-redesign.md) —— 页面切换动效重构设计（根因诊断/语义分层 Tab·Push·Overlay/美学与 HCI 六维评估/架构落点/参数规格/落地清单；hci-optimization epic 的动效语义与编排决策 SSOT；2026-11-23 拍板整体方案）
- [audit-hardening.md](design/audit-hardening.md) —— 评估补强开发计划（2026-12-27 全项目评估的三批次路线：P0 正确性与安全热修/P1 健壮性与纪律偿还/P2 产品拍板项；批次理由与验收口径住本档，行动项台账=context/archive/audit-hardening/todos.md）

## project/

工程索引与编码规范（数据/规则住 docs/project/，规约住各 skill）：

- [index.md](project/index.md) —— 功能落点索引数据（代码落点/跨域隐式契约两块+跨仓复用源；登记纪律=shiguang-index skill）
- [coding-standards.md](project/coding-standards.md) —— 拾光编码规范（分层矩阵/落点决策表/arch-guard R1–R6 红线正文与违例处置/测试规约/维护触发器；机械闸镜像规则不立法）
- [ui-design.md](project/ui-design.md) —— 拾光 UI 大面规范（零外引终态：色彩/排印 tokens/布局标尺与物理约束/文案词汇表/BlockRenderer 形态契约；前身 design/ui-spec.md 迁入，页面级内容拆 design/ui-pages.md）

## playbook/

AI 行为层内容源（MCP prompts 与分发 SKILL 同源不分叉，schedule-app.md §7）：

- [clarify.md](playbook/clarify.md) —— 澄清流程（问答次序/最小澄清/spec 规范/犒赏收尾/多人假设标注/背景碰撞即澄清）
- [decompose.md](playbook/decompose.md) —— 拆解流程（粒度阶梯/两类长任务出鞘/Landing Gear）
- [schedule.md](playbook/schedule.md) —— 排程流程（先读后排/校准指标解读/护航邀功/叙事双语气/背景软政策与特异性优先）
- [govern.md](playbook/govern.md) —— 清单治理与复苏（清淤/悬空话术/Clean Slate SOP/中性语言禁令/背景预算与过期清理）
- [dump.md](playbook/dump.md) —— 大脑倾倒（整段文本批量入池/零散信息三通道路由/背景捕获纪律）
