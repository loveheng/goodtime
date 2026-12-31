---
dev-loop: devlog
format: v1
epic: perf-read-scope
total-merged: 0
last-merge: none
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-12-30] [变更]: 分片1 读面批量化+LoadScope：BridgeRepositoryPort 增 plansByIds/artifactsByBlockIds（原生单查询覆写+逐条兜底）、新增 LoadScope 单次装载缓存、ScheduleQueries 可选 scope 复用、loadScheduleDay 批量替换 N+1；不动 Schema 与 revision
- [2026-12-30] [验证]: toolbox run build-apk → arch-guard 8/8+构建+产物校验通过；./gradlew test 全量通过（含 BatchReadTest 等价性与 ScheduleDayDataTest 读次量化钉）；toolbox run docs-lint → 通过
- [2026-12-30] [变更]: 分片2(2a)：新增 core/action/RevisionFlow.kt 共享 coalesceRevision（首帧即时+80ms静默合并），9 个 VM 消费端统一接入，不动仓储 revision 计数契约；8 个 VM 测试 tearDown 排空 debounce timer
- [2026-12-30] [验证]: toolbox run build-apk → arch-guard 8/8+构建+产物校验通过；./gradlew test 全量通过（含 RevisionCoalescingTest 虚拟时间钉）；toolbox run docs-lint → 通过
- [2026-12-31] [变更]: 分片3 其余读面 N+1 收敛：plansByIdMap 共用批量读、FixedSlot.resolveForDate 派生单源；getSchedule 视窗块/固定占用/计划(含≤3级父链)批量、getHistory/weekOverview 计划批量与固定占用单读、reflowDay/reflowSqueeze 固定占用单读+计划批量、SubpagesViewModel LoadScope 复用 settingsAll、NowNextSpec 标签计划批量
- [2026-12-31] [验证]: toolbox run build-apk → arch-guard 8/8+构建+产物校验通过；./gradlew test 全量通过（含 ReadBatchingTest 读次量化钉）；toolbox run docs-lint → 通过
- [2026-12-31] [决策]: 2b/2c 拍板：2b 否决（与 2a 重叠+破坏 revision 逐写 +1 契约）；2c 暂缓（改公共签名+9消费端+事务域追踪，表级域无法排除草稿写触发的 settings 订阅重载，收益/风险不匹配）→ decisions.md ADR 落盘
- [2026-12-31] [验收]: 真机验收(release 1.3.0+44093, PLQ110 Android17)：冷启动5次 TotalTime 117–125ms(中位118ms) 达标<2s；设置长页滚动 gfxinfo 496帧 p50=5ms/p90=7ms/p95=7ms/p99=16ms janky 7.06%；无崩溃。限制：真机日视图/清单为空态，有内容日视图滚动60fps待有数据后补测
