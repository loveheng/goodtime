---
memo: todos
format: v3
---

# 待办列表

## misc
- [ ] [2026-12-29] (验收) (层:L2) (重:中) (misc) audit-hardening 收官移交三真机观察项：①release+goodhub 同签名 Binder 复验 ②proguard 混淆面复核 ③Keystore 损坏恢复演练——真机在场时逐项清，详见 docs/design/audit-hardening.md §6 (src: ai, audit-hardening ::done 收官移交 2026-12-29)
- [ ] [2026-12-29] (风险) (层:L2) (重:轻) 查 adjust_blocks/propose_schedule 两个疑似 bug：move 仅 start_min 坍缩 5 分钟；melted 块仍挡 propose 占用碰撞——groom 注记（2026-12-29）：Dart 时代取证，迁移铁律「语义逐位不变」意味着 Kotlin 侧可能仍存在（grep 无法定论，碰撞过滤需通读 ProposeHandler）；首排程实战复验，不可复现即闭 (src: ai, MCP 排程实战取证 2026-10-10；2026-12-29 groom 挂复验注记)
- [ ] [2026-12-28] (验收) (层:L2) (重:中) (misc) 深色表面体系真机走查：暗色下设置页卡片阶梯 ΔL* 可辨性 + 开关/SegmentedButton 选中态（brandBright #7986CB）对比度 + 弹层 surfaceSheet 浮档——收敛条件=阶梯仍不足或色相偏移不可接受则只回炉 token 值不回炉结构（ADR=settings-dark-surface） (src: ai, settings-dark-surface 轮 2026-12-28)
- [ ] [2026-10-11] (排障) (层:L2) (重:中) 真机复验发起回执：重装后复点「发出邀请」，把新文案「没发出去：<原因>」带回定位真伤（prekey 404/401/网络/token），再修传输或会话层 (src: ai, compose 回执诚实化 2026-10-11)
- [ ] (待拍板) Q11 图片凭证接入深度与时机（端侧 OCR 取字 / ML Kit 选型 / 批次） (层:L1) (重:轻) (src: fact 草案 §7-Q11) (2026-10-07)
- [ ] (功能) 多人轨去重（重复/冲突/互补）留 Phase 4 UI 时定 (层:L3) (重:中) (src: collab 草案 §3)
