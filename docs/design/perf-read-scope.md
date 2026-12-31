---
status: active
updated: 2026-12-30
---

# 读面批量化与装载作用域缓存性能调优

> 目标：收敛今日页单次装载的 SQL 读次，消除 N+1 与重复全表读；不改行为契约、不改
> `ShiguangSchema`（严禁变更红线 + golden 向量对拍）、不动 `revision` 语义。

## 1. 诊断（实证）

`loadScheduleDay`（`ScheduleDayData.kt`）单次今日装载约 18+N+M 次 SQL 读：
- `settingsAll()` 全表读 5~6 次（`getSettings` / `isBreakdown` / `orphanDigest` /
  `danglingPlans` / `needsClarification` 各自直读）；
- `listPlansRaw(false, null)` 3 次（digest 三查询同形）；
- `planById` 每关联计划一次（N 次）、`artifactForBlock` 每可见块一次（M 次）。

`revision` 写放大（`NativeSqlRepository.kt`）使任一写触发 5 个 VM 级联全量重载，
反复放大上述开销——本次不动 `revision`（另案评估消费端 debounce）。

## 2. 方案（分片 1）

1. `BridgeRepositoryPort` 增量新增两个批量读方法（纯读不 bump `revision`）：
   - `plansByIds(ids)`：单条 `WHERE id IN (...)` 替代逐条 `planById`；
   - `artifactsByBlockIds(blockIds)`：单条 `JOIN ... WHERE b.id IN (...) AND a.state != ?`
     替代逐块 `artifactForBlock`，返回 `blockId → 凭证 MCP JSON` 映射。
   - 接口给逐条兜底默认实现，`NativeSqlRepository` 覆写为单查询。
2. `LoadScope`（`core/action`）：单次装载作用域读缓存，共享 `settingsAll()` 与
   `listPlansRaw(false, null)` 快照；不跨 revision、不跨装载（与「revision 驱动每次
   重载」一致，零脏读），串行访问无并发锁需求（K3）。
3. `ScheduleQueries` 增可选 `scope` 参数，内部 `readSettings()` / `readPlansRaw()`
   经作用域复用；未传 `scope` 的既有调用点（MCP 工具面）行为零变化。
4. `loadScheduleDay` 新建 `LoadScope`，用 `plansByIds` / `artifactsByBlockIds` 替换
   逐条循环，保持 `planIds` 键序与 `blocks` 顺序。

预期单次今日装载 SQL 读次从 ~18+N+M 收敛到 ≤10（固定 6 + 批量 2 + digest 派生），
`settingsAll` 5~6→1、`listPlansRaw` 3→1、`planById` N→1、`artifactForBlock` M→1。

## 3. 验收口径

- 行为等价：`ScheduleDayDataTest` 既有装配/digest 用例 + 新增 `BatchReadTest`
  （批量读等价性、空集、voided、缺失/无凭证块、纯读不 bump `revision`）。
- 量化钉：`ScheduleDayDataTest` 新增计数型 `SqlStore` 包装断言单次今日装载
  `settingsAll=1`、`listPlansRaw=1`、`plans IN=1`、`artifacts JOIN=1`、总读次 ≤10。
- 构建：`toolbox run build-apk`（arch-guard-kotlin + 全测门槛 + 构建 + 产物校验）。

## 4. 分片 2（2a：消费端静默合并，2026-12-30 采纳）

`revision` 写放大的正解按契约冲击由低到高三案：2a 消费端 debounce（不改仓储接口
与 `RepositoryRevisionTest` 计数，仅调整 VM 刷新时序）/ 2b 发射端合并窗口（破坏
revision 逐写 +1 契约）/ 2c 升级为带变更域事件流（改公共签名，命中准入否决信号 #4）。
采纳 2a。

- `core/action/RevisionFlow.kt` 新增共享操作符 `Flow<Long>.coalesceRevision(quietMs=80L)`：
  `merge(src.take(1), src.drop(1).debounce(quietMs))`——首帧即时放行（守启动 <2s
  与闸门即时翻转），此后连续写合并为一次重载；`80ms` 覆盖同一命令批次内毫秒级连续
  bump（批量确认逐条 CAS / 快记草稿即写即存），低于点击刷新可感知阈值。
- 9 个 VM 消费端统一接入（避免「同一处理写 9 遍」命中否决信号 #2）：Today / Plans /
  Gate / Settings / Subpages / PlanFacts / PlanBackground / PlanDetail / FactSheets；
  `FactSheetsViewModel.revision` 类型 `StateFlow<Long>` → `Flow<Long>`（composable 侧
  `collect` 兼容）。
- 仓储 `revision` 计数契约、`BridgeRepositoryPort.revision` 签名均不动。
- 测试：`RevisionCoalescingTest`（虚拟时间验证首帧即时、连续 bump 合并末值、隔窗另起
  一帧、仓储逐写 +1 契约）；8 个 VM 测试 `tearDown` 在 `resetMain()` 前排空调度器，
  避免 `debounce` 待发 timer 与 `resetMain()` 并发访问（生产代码零扭曲）。

## 5. 分片 3（其余读面 N+1 收敛，2026-12-31）

- `core/action/BridgeRepositoryPort.kt` 增 `plansByIdMap(ids)` 共用批量读助手；
  `FixedSlot.resolveForDate(slots, date)` 抽固定占用派生单源（`NativeSqlRepository.fixedSlotsForDate` 同源）。
- `ScheduleQueries.getSchedule`：视窗块单 `blocksInRange`、固定占用单 `listFixedSlots`、
  计划随视窗+凭证一次性 `plansByIds`（含 ≤3 级父链祖先批量预取，支撑背景继承）；
  消除逐日 `blocksOnDate`/`fixedSlotsForDate` 与逐计划 `planById`。
- `ScheduleQueries.getHistory` / `weekOverview`：计划批量读；`weekOverview` 固定占用单读。
- `ScheduleOpsHandler.reflowDay` / `reflowSqueeze`：同日固定占用由两次读收敛为一次；
  可动块计划批量读。
- `SubpagesViewModel.reload`：用 `LoadScope` 复用 `settingsAll`（原 raw 与 `getSettings` 各读一次）。
- `NowNextSpec.computeNowNext`：当前/下一个卡片标签计划一次批量读。
- 量化钉：`ReadBatchingTest`（getSchedule/getHistory/weekOverview/reflowDay 读次断言 +
  父链背景继承等价）。全部走 JVM 真库单测。

## 6. 边界与未纳入

- 索引缺口不改：受 `ShiguangSchema` 契约红线约束，且开销主因是查询次数而非单表扫描。
- **2b（发射端合并窗口）：否决**。与 2a 消费端 `coalesceRevision` 重叠（`StateFlow` 对慢
  消费者本就 conflate），且破坏 `RepositoryRevisionTest` 逐写 +1 契约与 D16 刷新面语义，
  还叠加发射窗 + 消费端 80ms 双延迟。
- **2c（带变更域标签的 revision 事件流）：暂缓**。成本/风险大于收益：需改公共端口与 9 个
  消费端、2 个实现，并在 ~13 处 `repo.transaction` 的泛型 `SqlTxn` 写路径追踪表级域；
  高频草稿写属 `app_settings`，表级域仍无法排除订阅 settings 的 VM，需再做键级细分；
  漏标域会导致静默陈旧 UI。收敛条件：真机 profile 证明跨域/草稿写重载仍占主耗时，且完成
  逐 VM×域依赖矩阵与键级 settings 分类后，再走 ADR 与 Expand-Contract 重新评估。
- 端侧性能量化（启动 <2s / 60fps）无实测对账，留真机最终验收位；本片收益以 JVM 真库
  读次/合并钉背书。

## 7. 真机验收记录（2026-12-31）

- 设备：PLQ110（Android 17 / SDK 37，序列号 3B161700Y0600000）；产物：prod release
  1.3.0+44093（sha256 `547445c871596711057b351f8e22928d07cf25d949c087e2f09a8e86cfe42bb1`）。
  debug 包与设备既有 release 签名不一致未覆盖安装，验收以同签名 release 包进行。
- **启动 <2s（COLD）**：`am start -W` 5 次（force-stop 后）TotalTime = 125 / 118 / 118 /
  120 / 117 ms，WaitTime = 127 / 119 / 119 / 121 / 118 ms → 中位 118ms，最大 125ms，达标。
- **滚动帧统计（代理面，见限制）**：设置长页 6 次上下滑动，`dumpsys gfxinfo` 共 496 帧；
  p50 5ms / p90 7ms / p95 7ms / p99 16ms；janky 35 帧（7.06%），慢 UI 线程 1、慢绘制 17。
- **稳定性**：验收期间 logcat 无 FATAL EXCEPTION / AndroidRuntime 崩溃，前台保持
  `NativeMainActivity`。
- **限制/待补**：真机库当日及近页无日程数据（日视图/清单为空态），日视图有内容滚动 60fps
  无法直接实测；上项为设置长页滚动代理。待真机有日程数据后补测日视图滚动，并复核
  日视图/清单业务场景。
