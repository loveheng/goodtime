---
dev-loop: memory
format: v1
epic: perf-read-scope
total-merged: 1
last-merge: 2026-12-31
---

# perf-read-scope

- [挂载] docs/design/perf-read-scope.md

## 已完成工作（2026-12-31，devlog 8 条归并）

- 分片 1 读面批量化+LoadScope：`BridgeRepositoryPort` 增 `plansByIds`/`artifactsByBlockIds`（原生单查询覆写+逐条兜底）、新增 `LoadScope` 单次装载缓存、`ScheduleQueries` 可选 scope 复用、`loadScheduleDay` 批量替换 N+1；不动 Schema 与 revision。量化钉：`BatchReadTest` 等价性、`ScheduleDayDataTest` 读次。
- 分片 2a：`core/action/RevisionFlow.kt` 共享 `coalesceRevision`（首帧即时+80ms 静默合并），9 个 VM 消费端统一接入，不动仓储 revision 计数契约；`RevisionCoalescingTest` 虚拟时间钉；8 个 VM 测试 `tearDown` 排空 debounce timer。
- 分片 3 其余读面 N+1 收敛：`plansByIdMap` 共用批量读、`FixedSlot.resolveForDate` 派生单源；`getSchedule`（视窗块/固定占用/计划含 ≤3 级父链批量）、`getHistory`/`weekOverview`、`reflowDay`/`reflowSqueeze`、`SubpagesViewModel` 复用 `settingsAll`、`NowNextSpec` 标签计划批量；量化钉 `ReadBatchingTest`。
- 每片验证：`toolbox run build-apk`（arch-guard 8/8+构建+产物校验）+ `./gradlew test` 全量 + `toolbox run docs-lint` 均通过。
- 真机验收（release 1.3.0+44093，PLQ110 Android 17）：冷启动 5 次 TotalTime 117–125ms（中位 118ms，达标 <2s）；设置长页滚动 gfxinfo 496 帧 p50=5ms/p90=7ms/p95=7ms/p99=16ms，janky 7.06%；无崩溃。

## 决策与拍板

- 2b（发射端合并窗口）：否决——与 2a 消费端合并重叠，且破坏 revision 逐写 +1 契约与 D16 刷新面语义。
- 2c（带变更域标签的 revision 事件流）：暂缓——改公共签名+9 消费端+事务域追踪，表级域无法排除草稿写触发的 settings 订阅重载；收敛条件与重评路径见设计 §6。
- 真机验收限制：真机库当日及近页无日程数据，日视图有内容滚动 60fps 待有数据后补测。

## 断点
- [断点] 下一步：实现+单测+真机验收完成（分片1-3 完工、2b否决/2c暂缓），已提交 da5ca99 并推送；剩余补测=真机库有日程数据后补日视图滚动 60fps 与清单业务场景
