---
dev-loop: devlog
format: v1
epic: misc
total-merged: 2
last-merge: 2026-12-30
---

（空——2026-12-30 归并：39 条进 memory.md「已完成工作」，提炼口径=日程页 overflow 修复/debug-bridge 0.5.5+walkthrough-pages 走查补缺/settings-dark-surface 深色体系/Tab 残影七次拍板收口/MCP prompts 实装/日历投影五切片；此后新条目继续追加）
- [2026-12-31] [验证]: audit-hardening 真机观察①②清证：①同签名 Binder——goodhub release 包(同 keystore 12c067f…, v4021)替换 debug 包装机，日志 [plugin-mount] ✓ 本地插件 拾光 shiguang｜自动挂载，dumpsys services 见 bind app.shiguang.shiguang/.ShiguangMcpBinderService hasBound=true 无 SecurityException；复验后已恢复原 debug goodhub+数据 ②proguard 复核——真机拉取 release APK dex：IMcpChannel/Stub/Proxy、RelayProtocol*、BouncyCastleProvider、kotlinx.serialization 均保留；release 启动+经 goodhub 挂载 listTools 通过
