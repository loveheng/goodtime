---
status: draft
updated: 2026-12-30
---

# 拾光 · recovery_vault 换机恢复生产接线

> 契约出处：collab-schedule-draft §5.3、fact-user-relay-draft §7-Q12（v3 拍板：金库包裹钥=登录密码派生、改密原子重封）。2026-12-30 用户拍板采纳「登录流身份缺失→静默恢复」方案（misc 台账 #4，原待办「包裹钥独立于登录密码」红线已被 v3 取代）。

## 1. 现状与缺口

模型层全链已就位：注册封库（Registration.kt）、改密重封（AccountSession.changePassword）、`GET/PATCH /v1/users/me` 携带 recovery_vault（AuthApi.kt）、`restoreIdentityFromVault`（AccountSession）。缺口=**生产登录流零接线**：`establishSession` 登录后只取 user_id，本机无身份时既不取金库也不引导；唯一调用点在 debug 桥（NativeDebugBridgeWiring）。

## 2. 拍板方案（四段定稿 2026-12-30，用户采纳）

- **接入点**：`AccountSession.login()` 末尾——`identityStore.load()` 为空即调 `restoreIdentityFromVault(password, username)`（登录密码在握，免二次输入，免密无感就绪）。
- **三分支语义**：
  - 恢复成功 → 协同身份就绪（MSK 落安全区 + IdentityStore 入账）；
  - 服务端无金库（返回 false）→ 保持纯登录态，走既有注册引导；
  - `RecoveryVaultException`（密码错/信封坏）→ 向上传播，**禁静默半盲**——AccountViewModel 捕获后 SnackBar 明示「重新生成身份」后果（原协同历史无法在本机解密）。
- **否决备选**：AccountPage 手动「恢复身份」入口——多一步用户操作，违背 v3「免密无感」语义。
- **失败时序**：恢复置于 establishSession 之后，登录态与身份不因恢复失败回滚（登录成功是事实，恢复失败仅影响协同面）。

## 3. 验收口径

- 单测：登录自动恢复三分支（有金库恢复 / 无金库纯登录 / 金库损坏明示异常）走 MockAuthRelay 扩展。
- 真机批（与 misc 三观察项同批）：换机场景全链演练 + signedPreKeyPub 空占位对同信包解密影响复验（UNCERTAIN 标记）。
- 交付线 = arch-guard + `./gradlew test` 全绿。

## 决策日志

- 2026-12-30 用户拍板：采纳登录流静默恢复（方案 A），否决手动入口（方案 B）。
