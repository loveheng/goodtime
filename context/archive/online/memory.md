---
dev-loop: memory
format: v1
epic: online
total-merged: 8
last-merge: 2026-12-30
state: maintenance
---

- [挂载] ../shiguang-relay/README.md（**独立仓** /home/zzh/app/shiguang-relay，契约版本账 + 进度 SSOT）

# online —— 协同中继上线（relay 独立仓 Phase 0 → Phase 4 全链）

> 本 memory 为 2026-12-30 收口提炼版：Phase 0–4 全链完工过程记录见 git 历史（本文件原 345 行）与 relay 独立仓 README；Flutter/Dart 时代端侧实现细节已随 P5 迁移退役，现行为 Kotlin 侧（collab 域）。

## 定位与硬边界

- **代码 SSOT=独立仓 `/home/zzh/app/shiguang-relay`（Go，零拾光依赖）**；本 epic 只记决策/验证/断点。
- 停火协议（fact §7.1-5）：Phase 0 契约冻结 tag `v0.1.6-contract` 后解除；此后逐切片 commit 不再打 contract tag；`v0.1.7-contract`（recovery_vault，零 DDL）。
- relay 公网地址走配置文件注入（`config/relay.env` 的 `RELAY_BASE_URL`，用户不希望在命令里写）。

## 里程碑（提炼）

- Phase 0 契约冻结（proto 双端生成 + DDL 10 表）→ Phase 1 服务端最小闭环 1.1–1.8（鉴权/注册 PreKey 托管/好友域/协同动作/发现同步/WSS Hub/部署网关）→ Phase 2 端侧密钥域+注册+密封+WSS+管道+双机对测 → Phase 3 FSM/Outbox/FreeMask/装配 → Phase 4 编排+六页 UI+冷启动常驻 → 四人云南七日游真 relay 全功能场景收口（473/473 全绿，2026-10-25）。
- main 侧 Binder 拆分化：轴 A 传输无关内核（handleJsonRpc）→ 轴 A→Binder 终点（goodhub 宿主真机 e2e，2026-10-14 D.1/D.2 门禁过）→ Step 2 纯 Dart 化三处解耦 → Step 4 MCP over relay 最小闭环 → MCP 暴露面收口（2026-10-15 回环-only + 隐藏入口 + relay 默认关）→ R2 发布链（版本化 key + no-cache，CDN 串版教训）→ F1 Binder `_async`+onEvent 终帧切片（2026-10-17，并行调用串行竞争修复）。
- 关键契约事实（历史全档见 git）：bundle_id 服务端发号（空=建包判据，迁号三处幂等）；WSS 纯路径建连 token 不进 URL、握手后 protobuf 二进制帧；sync 回包无 key_ver（SealedPayload 自描述）；relay 注册限流 3/min 按尝试计数且 429 也烧配额——退避须对齐下一分钟窗口边界+抖动。

## 遗留（::done 三选一转待办）

- F1 真机 goodhub 并行场景 e2e（无中断复验）+ goodhub 侧改动单独 commit → misc `(验收)` 待办（context/todos.md）。
- R2 真机自更新全链（检查更新→sha 校验→隐藏入口/回环/宿主 bind 复核）→ 同批真机项。
- 轴 B 第二段（shiguang_mcp 纯 Dart 包）与轴 C relay 传输接入：待宿主驱动，保持未动工（不建空壳纪律）。

## 断点
- [断点] 已完结：Phase 0-4 全链 + Binder 拆分化 + 暴露面收口全部落地（提炼版 memory 2026-12-30）；真机验收项移交 misc 待办后收口
