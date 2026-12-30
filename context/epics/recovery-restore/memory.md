---
dev-loop: memory
format: v1
epic: recovery-restore
total-merged: 8
last-merge: 2026-12-30
---

# recovery-restore

- [挂载] docs/design/recovery-restore.md

## 已完成工作（2026-12-30，devlog 8 条归并）

- 登录流身份缺失自动恢复（方案 A 拍板）：AccountSession.login 末尾 identityStore.load()==null 时 restoreIdentityFromVault 静默还原；RecoveryVaultException 由 AccountViewModel 明示后果；恢复置于 establishSession 后不回滚会话态。三分支单测（恢复/无金库/损坏）11/11 绿。SPK 空占位留 UNCERTAIN 待真机。
- 块绑定说明实体 v8 落地（§11 拍板行 ef4f3e1 找回）：plan_notes 表+note_id 软引用+note_override 本地列，迁移幂等+golden 升 v8；upsert_plan_note 进工具面（14→15），删=同事务解绑 human-only；UI 块浮层覆盖优先回落共享。
- 模拟器实测两真发现：①NativeToolFace.call 漏 upsert_plan_note 分发——已修；②MCP 回环中文体写 10s SO_TIMEOUT 掐断——根因=readBody 按字符数读字节长度的体，改逐字节读头+按字节读满，回归钉 multiByteUtf8BodyRoundTrips；模拟器复验中文体 0.23s 落库全链通。

## 断点
- [断点] 下一步：恢复链路真机批（换机全链演练 + SPK 空占位 UNCERTAIN 清证 + misc 三观察项同批）；模拟器面全部收官待 git 提交
