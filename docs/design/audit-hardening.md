---
status: active
updated: 2026-12-30
---

# 拾光 · 评估补强开发计划（audit-hardening）

> 来源：2026-12-27 全项目评估（代码/功能/文档三面盘点，30 项发现）。本档承载批次划分理由与验收口径；行动项明细（file:line 逐条证据）唯一事实源 = `context/archive/audit-hardening/todos.md`（epic 已归档），本档不复制任务拆解。

## 1. 问题基线

评估确定的核心形态是「契约说有、代码说无」：deadline 校验因非空 Boolean 与 null 比较恒假而失效；update_fixed_slots 缺 slots 键静默清空全部固定占用；delete_plan 在 foreign_keys=ON 下与裸 REFERENCES 相撞且 KDoc 承诺的级联未实现；Binder 5s per-call 超时注释宣称而实现缺失。安全面两项：HTTP 回环传输（127.0.0.1 为设备级回环，本机任意 App 免权限可达）零限额零超时且 token 就绪存在竞态窗口；Binder 层绕过日志门面直印日程帧进 Release logcat。

## 2. 批次定义与依据

| 批 | 范围 | 划分依据 |
|---|---|---|
| P0（A1–A9） | 正确性与安全热修 | 单点修复+红→绿回归测试；先还契约断层与安全低估面，改动面小可逆 |
| P1（B1–B10） | 健壮性与纪律偿还 | 事务边界统一/校验单源化/ResidualHandler 拆分/UI 边界修复/文档治理（index.md 重建+SSOT 勘误）；依赖 P0 同文件修复先行 |
| P2（拍板后立项） | 产品功能 | 管家浮出面（SSOT §8 晨间 digest/孤儿冷藏/悬空警报）、today_energy 口径、协同域去留——三项均需用户拍板后才立项 |

## 3. 验收口径（写死）

- 每片红→绿：先落复现缺陷的回归测试，修复转绿；交付线 = `toolbox run arch-guard` + `cd android && ./gradlew test` 全绿。
- MCP/Binder/HTTP 面（A6/A7）追加 release 包真机冒烟（R8 冒烟闸门未过不发布）。
- 文档治理片走 `toolbox run docs-lint` 门禁。
- 结构性项（A3 delete_plan 级联、B5 ResidualHandler 拆分）开工先过方案定稿门（四段定稿待拍板，方案轮不开工）。

## 4. 待拍板决策点

1. 管家浮出面立项（SSOT §8 承诺的晨间 digest/孤儿冷藏/悬空警报全树零实现，立项先回 §8 补实现口径）→ **2026-12-27 已拍板立项，B11 落地（见 §5）**
2. today_energy 口径（代码允许 AI 写+日切无重置 vs SSOT §11 手动点选+日切自动重置，二选一回写）→ **2026-12-27 已拍板，见 §5**
3. 协同域去留（relay 生产化+D27 入口门禁，或入口隐藏降级）→ **2026-12-27 已拍板，见 §5**

## 5. 决策日志（收官归档 2026-12-29）

- 2026-12-27 A3 delete_plan 级联：用户四段方案定稿（方案 A + 子树整体删除）。单事务级联（背景销毁→artifacts detach→blocks 解绑→计划叶先删除）；外键 NO ACTION 护栏保留、否决 DDL CASCADE。删除语义为全子树递归，§11 留痕已标注
- 2026-12-27 B12 today_energy 口径：以代码现行为准（修文档不改码）——AI 可经 update_settings 写 today_energy、日切不重置；UI 点选与 AI 调整双通道并存（SSOT §6/§11 已回写）
- 2026-12-27 B13 协同入口门禁：用户拍板「入口门禁」——SettingsPage 协同段 RELAY_BASE_URL 非空门禁，未配置生产值时入口不显示（D27 落实）
- 2026-12-27 B5 拆分：方案 A 放行，ResidualHandler 按域机械搬运四阶段（Backgrounds→Facts→Settings→ScheduleOps），命令形状/API 面零变更（1421→88 行仅余 delete_plan/delete_artifact）
- 2026-12-27 B11 管家派生三链：orphanDigest+isRefrigerated / danglingPlans / needsClarification 三切片落地，常量 CLARIFY_STALE_DAYS=14、HIGH_RESISTANCE_MIN=180 落 ScheduleRules；红测暴露跨域双计缺陷（孤儿+需澄清一计划双条目），补域间互斥规则（有子树归悬空域、有未答项归需澄清域）
- 2026-12-29 物理挤压自动 reflow 挂接（#2 拍板）：A 总量超预算 或 B focus 块撞 AI 可动块双判 + 填充率红线 60% + 三级阻尼贪心（spark 优先 melted/庆祝豁免）+ 单事务落库 + data.undo 预像；restoreReflow 逐块 CAS 还原，human-only 不进工具面
- 2026-12-29 panic_clear 死锁收口（用户拍板「要」）：blockConflict 事务内重入 repo 读改纯函数（事务内禁 repo 重入读——DbWriteQueue 单线程持锁再入即死锁）；panic_clear/restoreReflow 均 human-only 无 AI 消费面，hint 保留重试指引

## 6. 收官状态（2026-12-29）

A1–A9 + B1–B13 全部落地，全量 test（prod+dogfood）与 arch-guard 8 条全绿。遗留三观察项均挂真机（release+goodhub 同签名 Binder 复验、proguard 混淆面复核、Keystore 损坏恢复演练），已移交 misc 待办台账；epic 进维护态。
