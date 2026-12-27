---
status: active
updated: 2026-12-27
---

# 拾光 · 评估补强开发计划（audit-hardening）

> 来源：2026-12-27 全项目评估（代码/功能/文档三面盘点，30 项发现）。本档承载批次划分理由与验收口径；行动项明细（file:line 逐条证据）唯一事实源 = `context/epics/audit-hardening/todos.md`，本档不复制任务拆解。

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

1. 管家浮出面立项（SSOT §8 承诺的晨间 digest/孤儿冷藏/悬空警报全树零实现，立项先回 §8 补实现口径）
2. today_energy 口径（代码允许 AI 写+日切无重置 vs SSOT §11 手动点选+日切自动重置，二选一回写）
3. 协同域去留（relay 生产化+D27 入口门禁，或入口隐藏降级）
