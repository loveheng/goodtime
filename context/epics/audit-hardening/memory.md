---
dev-loop: memory
format: v1
epic: audit-hardening
total-merged: 2
last-merge: 2026-12-29
state: maintenance
---

# audit-hardening

- [挂载] docs/design/audit-hardening.md
- [定位] 修 P5 迁移后原生栈审计硬化债：A 批安全/健壮性修复（A1-A9）+ B 批结构/文档面（B1-B13）。全程 NowNextSpecTest 已知 flaky（六次同形，单跑绿），全量回归以单跑复验为准。

## 决策日志

- 2026-12-27 A3 delete_plan 级联：用户四段方案定稿（方案 A+子树整体删除）。单事务级联（背景销毁→artifacts detach→blocks 解绑→计划叶先删除）；外键 NO ACTION 护栏保留、否决 DDL CASCADE；fixed_slots 取证为零引用不涉。方案稿曾写「复用 §399 ≤3 上限」——删除语义改全子树递归，§11 留痕已标注
- 2026-12-27 B12 today_energy 口径：用户拍板以代码现行为准（修文档不改码）——AI 可经 update_settings 写 today_energy、日切不重置；UI 点选与 AI 调整双通道并存（SSOT §6/§11 已回写）
- 2026-12-27 B13 协同入口门禁：用户拍板「入口门禁」——SettingsPage 协同段 RELAY_BASE_URL 非空门禁，未配置生产值时入口不显示（D27 落实）
- 2026-12-29 物理挤压 reflow（#2 拍板）：A 总量超预算 或 B focus 撞 AI 可动块双判 + 填充率红线 60% + 三级阻尼贪心 + 单事务 + data.undo 预像；restoreReflow 逐块 CAS，human-only
- 2026-12-29 panic_clear 死锁收口（用户拍板）：事务内禁 repo 重入读（DbWriteQueue 持锁再入即死锁），blockConflict 改纯函数

## 收官（2026-12-29）

- 2026-12-27 B5 拆分方案：方案 A 用户放行，ResidualHandler 按域机械搬运四阶段（Backgrounds→Facts→Settings→ScheduleOps），命令形状/API 面零变更，全量回归守护
- 2026-12-27 B11 管家派生三链落地（orphanDigest/danglingPlans/needsClarification），跨域双计补互斥规则；常量落 ScheduleRules（14 天/180min）
- 2026-12-27 B6/B7/B8 UI 边界三批：repo 收回 VM、裸 JsonObject 类型化、8 浮层态 rememberSaveable、全 UI !! 清零、吞错补反馈、稳定 id 键、TalkBack 语义
- 决策全文见挂载底子文档 docs/design/audit-hardening.md §5 决策日志（本档不复制）
- epic 收官：A1–A9 + B1–B13 全落地；余账三真机观察项转 misc 待办（context/todos.md）

## 正文提炼

### A 批（安全/健壮性修复，全数带红测）
- A1 deadline 校验恒假修复（tryParseIsoDate Boolean 恒假比较）+ tool_schemas.json 剥离 14 处 raw _meta.visibility（default-deny PRIVATE 单源回归注入）
- A2 update_fixed_slots 缺 slots 键由静默清空改拒 INVALID_REQUEST（显式 [] 清空合法保留）
- A4 propose rejectedIdx 真实写入（已拒项不重复拒绝、填充率不计已拒块）
- A5 swapBlock 补 expectedVersion CAS + applySwap 单事务重建 + 块级字段保留；upsertFacts 事务内 CAS 行数核对（0 行=VERSION_CONFLICT）
- A7 回环面：条数(≤100)/行长(≤16K)/Content-Length(≤1MB) 三限额 + soTimeout + McpController.enable token 就绪前置（原 null token 无鉴权窗口）
- A6 Binder per-call 5s 预算（BinderCallBudget 单元）+ 日志脱敏 ShiguangLog 门面 + worker shutdownNow
- A8 Manifest：allowBackup=false、死权限×2 撤除、WAKE_LOCK 显式化、签名 fail-fast 三档（齐/缺点名/显式回退）
- A9 更新链：sha256 必填化 + 下载双闸（CL 预检+流式计数 256MB）+ .part/旧成品清扫

### B 批（结构/一致性）
- B1 reflowDay 决策环纯内存贪心+单事务落库；panicClear 双模式单事务（原逐块提交中途冲突部分落地）
- B2 ISO 日期校验收敛 ScheduleDay.tryParseIsoDate 单源（删 action 层五份拷贝）
- B3 TimeProvider→LocalClock 访问对象（@Volatile 宿主覆写），业务取时收敛，库账戳不接（CollabRepository 口径）
- B4 wake/sleep 缺省三态统一 DEFAULT_WAKE=420/DEFAULT_SLEEP=1380（消除读面 0/420 分裂）
- B5 ResidualHandler 四阶段拆分毕：Backgrounds/Facts/Settings/ScheduleOps 四 handler（自足类 repo 注入），ResidualHandler 1421→88 行仅余 delete_plan/delete_artifact；CommandHandler 分域五件
- B9 文档勘误：docs/project/index.md 重建 Kotlin 落点表（原 Dart 路径全失效）；SSOT §6 工具面十四个勘误；§12 stdio-bridge/e2e-check 标 P5 退役

### 过程教训（防复发）
- 同文件多 safe-patcher 补丁并行提交竞争出 0 匹配假阴性——同文件补丁一律串行；内联参数遇 Kotlin 单引号嵌套转义炸→走 edit_file
- 编译错误常发于漏 import（B3/B5 两阶段共四次）——机械搬运后先 compile 再跑测

## 断点
- [断点] 已完结：A1-A9 + B1-B13 全落地，三真机观察项移交 misc 待办；决策日志归档 docs/design/audit-hardening.md §5
