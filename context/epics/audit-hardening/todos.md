---
memo: todos
format: v3
epic: audit-hardening
---

# audit-hardening · 域内待办
- [ ] [2026-12-27] (优化) (层:L2) (重:中) 物理挤压自动 reflow 挂接（现 reflow_day 仅电量降档与手动触发；SSOT §11 水流模型要求 place/shift 挤压触发链）——依附管家浮出面或独立小切片 (src: ai, 全项目评估 2026-12-27)
- [x] [2026-12-27] (风险) [long] (层:L1) (重:轻) R8 首启后 release 真机冒烟未过前不发布（proguard-rules.pro UNCERTAIN 注记，发布闸门靠纪律不靠流程） (src: ai, 全项目评估 2026-12-27) **模拟器冒烟毕 2026-12-27**：HTTP 面 release 包全绿（initialize/tools/list 14 工具/list_plans 调用链通；A7 负向——错 token/无 token 401、>1MB Content-Length 413、恶意 Origin 403、无 Origin 放行）；Binder 面 debug 包通（goodhub 宿主信任白名单+签名权限同签名下自动挂载，B1 dispatch/terminal 正常）；首启 4 步引导 + 主界面全链渲染无崩溃（release 进程存活、Displayed +1s17ms）；**遗留挂真机**：release+goodhub 同签名真机 Binder 复验、proguard 混淆面真机复核 (2026-12-27)
- [x] [2026-12-27] (风险) [long] (层:L1) (重:轻) 密钥安全区迁移 D11 已执行（MSK 作废重登录/重注册）——观察首启未登录态引导与 Keystore 损坏恢复场景 (src: ai, 全项目评估 2026-12-27) **首启观察毕 2026-12-27（模拟器）**：未登录态冷启动（卸载重装全新数据）4 步引导完整可走（起床/睡觉→一周节奏→排程偏好→关于你），完成后主界面正常渲染；**Keystore 损坏恢复场景模拟器未覆盖**（无 root，/data/data 不可达）——真机遗留 (2026-12-27)
