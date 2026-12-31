---
dev-loop: memory
format: v1
epic: perf-read-scope
total-merged: 1
last-merge: 2026-12-31
state: maintenance
---

# perf-read-scope

- [挂载] docs/design/perf-read-scope.md

## 结论（2026-12-31 ::done 收尾）

- 分片 1/2a/3 全部落地：读面批量化（plansByIds/artifactsByBlockIds/LoadScope/plansByIdMap）、revision 消费端 coalesceRevision(80ms)、其余读面 N+1 收敛；不动 Schema 与 revision 契约。量化钉 BatchReadTest/ScheduleDayDataTest/RevisionCoalescingTest/ReadBatchingTest 全绿；每片 build-apk+`./gradlew test`+docs-lint 通过，提交 da5ca99 已推送。
- 真机验收（release 1.3.0+44093，PLQ110 Android 17）：冷启动中位 118ms（<2s 达标）；设置长页 496 帧 p95=7ms，日视图有内容 583 帧 p99=11ms 60fps 达标；清单愿望池场景通过；无崩溃。真机测试数据（4 块+1 则快记）待人工清理。
- 决策（2b 否决、2c 暂缓、验收限制）与拍板见 Ref: docs/design/perf-read-scope.md §6 §7。

## 断点
- [断点] 已完结：分片1/2a/3读面批量化+写放大收敛+真机验收全达标，提交 da5ca99
