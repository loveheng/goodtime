---
memo: todos
format: v3
---

# 待办列表

## misc
- [ ] [2026-12-30] (测试) (层:L3) (重:中) native-migration 收口移交（功能/测试面）：①Consensus ADD_SLOT 重复候选去重（D28 拍板⑥：迁移完成后收敛数据面重复）②P0 时间基准 DST 跳变+时区骤变向量注入（可测子集 29 case 已落，余两点用 Kotlin java.time.ZonedDateTime 构造，rules.dst_timezone_defer 销项） (src: ai, native-migration ::done 收口移交 2026-12-30)
- [ ] [2026-12-30] (测试) (层:L4) (重:中) (misc) native-migration 收口移交真机/Day-2 组：①真机交互对拍轮（A 档手势中间态呼吸/吸附临界+B 档 S3 断连重试/S4 解封中态）②像素 diff 日常回归消费+手势对拍脚本与纯逻辑期望值逐条核对（管线就绪 58 组）③基线静态面挂账观察（FAC_S5-IME/FAC_S6/app_gate S1 瞬态/settings 退化/gallery 等价）④SecretStore 加密备份恢复+Doze TIME_TICK [long] 观察 ⑤P4 挂账随行三件（挂载 sheet 对位/MCP relay 传输装配随宿主驱动/像素基线缺 mcp S2+app_gate 组） (src: ai, native-migration ::done 收口移交 2026-12-30)
- [ ] [2026-12-30] (测试) (层:L2) (重:中) (misc) online 收口移交真机项：①F1 Binder _async 终帧并行场景 e2e 复验（goodhub 并行调用无中断）+ goodhub 侧改动单独 commit ②R2 真机自更新全链（检查更新→sha 校验→隐藏入口/回环/宿主 bind） (src: ai, online ::done 收口移交 2026-12-30)
- [ ] [2026-12-30] (测试) (层:L2) (重:中) (misc) background-context-draft 收口移交：凭证 UI 真机验收走查（微信分享短信→拾光→挂载 sheet 归属→凭证区「N 条原文待提炼」→AI 提炼→通关卡，金样本 #4 幕）——fact 六切片 2026-10-08 已全部完工提交，仅剩此项 (src: ai, BCD ::done 收口移交 2026-12-30)
- [ ] [2026-12-30] (测试) (层:L2) (重:轻) (misc) hci-optimization 收口移交：C 方案壳层顶栏恒驻转场手感真机验收（代码已落地，build+全测+docs-lint 全过） (src: ai, hci ::done 收口移交 2026-12-30)
- [ ] [2026-12-29] (测试) (层:L2) (重:中) (misc) audit-hardening 收官移交三真机观察项：①release+goodhub 同签名 Binder 复验 ②proguard 混淆面复核 ③Keystore 损坏恢复演练——真机在场时逐项清，详见 docs/design/audit-hardening.md §6 (src: ai, audit-hardening ::done 收官移交 2026-12-29)
- [ ] [2026-12-28] (测试) (层:L2) (重:中) (misc) 深色表面体系真机走查：暗色下设置页卡片阶梯 ΔL* 可辨性 + 开关/SegmentedButton 选中态（brandBright #7986CB）对比度 + 弹层 surfaceSheet 浮档——收敛条件=阶梯仍不足或色相偏移不可接受则只回炉 token 值不回炉结构（ADR=settings-dark-surface） (src: ai, settings-dark-surface 轮 2026-12-28)
- [ ] [2026-10-11] (修复) (层:L2) (重:中) 真机复验发起回执：重装后复点「发出邀请」，把新文案「没发出去：<原因>」带回定位真伤（prekey 404/401/网络/token），再修传输或会话层 (src: ai, compose 回执诚实化 2026-10-11)
- [ ] [2026-10-07] (风险) Q11 图片凭证接入深度与时机（端侧 OCR 取字 / ML Kit 选型 / 批次）——待拍板 (层:L1) (重:轻) (src: ai, fact 草案 §7-Q11)
- [ ] [2026-10-09] (功能) 多人轨去重（重复/冲突/互补）留 Phase 4 UI 时定 (层:L3) (重:中) (src: ai, collab 草案 §3)
