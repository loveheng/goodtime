---
dev-loop: devlog
format: v1
epic: recovery-restore
total-merged: 0
last-merge: none
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-12-30] [验证]: :core:model:test CollabAccountSessionTest 11/11（含新增恢复三分支三例）+ CollabRecoveryVaultTest 全绿
- [2026-12-30] [变更]: 登录流身份缺失自动恢复（用户拍板采纳方案 A）：AccountSession.login 末尾 identityStore.load()==null 时 restoreIdentityFromVault 静默还原；AccountViewModel 捕 RecoveryVaultException 明示重新生成身份后果；恢复置于 establishSession 后不回滚会话态。SPK 空占位留 UNCERTAIN 待真机复验
- [2026-12-30] [验证]: :core:model:test CollabAccountSessionTest 11/11（新增恢复三分支三例）+ CollabRecoveryVaultTest 全绿
- [2026-12-30] [变更]: 块绑定说明实体落地（SSOT §11 拍板行 ef4f3e1 找回，用户采纳 override 本地列方案，本会话附载施工）：schema v8（plan_notes 表 + blocks.note_id 软引用/note_override 本地列，迁移幂等）+ golden 向量升 v8（13 表）；命令层 upsert_plan_note/delete_plan_note（删=同事务解绑，human-only）；propose/adjust 加 note_ref/note_text/note_override（note_ref 校验存在+同计划，note_text 单事务内联建条）；MCP 工具面 14→15（upsert_plan_note 进面，钉子测试同步）；UI BlockSheet 块说明展示（覆盖优先回落共享）+ SSOT §11 台账行恢复回写
- [2026-12-30] [验证]: arch-guard 8 条过 + :core:model/action/mcp:test 全绿（golden 向量 2 case 升 v8；15 工具钉子更新）+ :app compileProdDebug 过 + docs-lint ✓；全量 test 首跑 1 失败疑似 NowNextSpec flaky 同形，复跑两轮全绿
- [2026-12-30] [模拟器实测]: 装包/首启无崩、schema v8 迁移实证（user_version=8 + plan_notes 表 + blocks note_id/note_override 双列）、MCP 隐藏入口启用 8765、15 工具面 + X-Api-Key 鉴权、坏 plan_id 快错穿透新 handler ✓；真发现①NativeToolFace.call 漏 upsert_plan_note 分发已修（44089 复装）；真发现②MCP 回环写（add_plan 既有同形 + upsert_plan_note）回包 10s 被 SO_TIMEOUT 掐断、note 写未落库、db-write 线程挂住期间空闲，settings 写飞快——需专项排障轮（转储 /data/anr trace_02-04）
- [2026-12-30] [变更]: MCP 回环写挂起根因修复：HttpTransport.readBody 旧实现经 BufferedReader 按字符数读 Content-Length（字节数）——多字节 UTF-8 体（中文）读到流尾仍欠字符必挂到 SO_TIMEOUT 掐断（凡中文体 MCP 写全灭，add_plan/upsert_plan_note 同形；读/错误路径/settings 无中文体飞快故此前难辨）。修复=serve/readBody 改逐字节读头 + 按 Content-Length 字节读满再 UTF-8 解码；补回归钉子 multiByteUtf8BodyRoundTrips
- [2026-12-30] [验证]: 模拟器实证：upsert_plan_note 中文体 0.23s 成功落库 + propose note_ref 绑定成功 + get_schedule AI 块携带 note_id + 块浮层「块说明」展示实证在场；HttpTransportTest 全绿（含新钉子）
