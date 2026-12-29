---
memo: todos
format: v3
epic: native-migration
---

# native-migration · 域内待办
- [ ] [2026-12-29] (测试) (层:L4) (重:中) P4｜真机交互对拍轮（合并自 A 档 S4+B 档 S3/S4）：①A 档手势中间态——长按 0.98 呼吸态与右滑 45% 吸附临界→精确位移注入+断言吸附位置与拒绝码（不进像素基线）；②B 档 S3 断连重试态（relay 断连横幅+重试中——网络注入面缺位，adb 断网/恢复驱动）+S4 E2EE 密钥校验中态（解封进行中中间态——时序面，真机手工走查形态）；D28 裁决：静态不可 seed 不进采图，18 组清单每页仅 S1/S2 进基线 (src: 用户, D28 拍板 2026-11-16（2026-12-29 groom 合并自 A 档 S4+B 档 S3/S4 两条）)
- [ ] [2026-11-11] (测试) (层:L3) (重:中) P0｜时间基准向量五点注入：DST 跳变（America/New_York 2026-03-08 与 2026-11-01）、闰日 2024-02-29、wake_time 00:01 前后各 5 秒、时区骤变（Asia/Shanghai→UTC）、32 位秒溢出（2038-01-19 03:14:07 UTC） (src: 用户, 2026-11-11 拍板)（2026-11-14 可测子集落地：time_basis_vectors.json 29 case（闰日/wake 秒级边界/epoch64）+ 184/184 绿；**DST 与时区骤变两点挂账 Kotlin 时钟基建**——Dart DateTime 无 tz 库不可注入，Kotlin 侧 java.time.ZonedDateTime 人工构造过目（rules.dst_timezone_defer）
- [ ] [2026-11-11] (风险) (层:L1) (重:重) P1｜保持 _async 占位帧 + onEvent 终帧切片与 -32000/-32603/-32001 错误码语义逐位不变（跨仓红线，违反即打回） (src: ai, 评估 R5)
- [ ] [2026-11-11] (测试) (层:L1) (重:中) P1｜MCP 契约与并发验收（G1 门判据：原生 MCP 并行调用不触发 -32000） (src: 用户, 2026-11-11 拍板 B3)
- [ ] [2026-11-11] (测试) (层:L2) (重:中) P2｜64 位列映射断言：逐表核对 Dart int → Long（created_at/updated_at/expires_at/seq/version 等），防 Int 静默截断 (src: 用户, 2026-11-11 定案)
- [ ] [2026-11-11] (测试) (层:L3) (重:中) P2｜P2 relay 契约联调双客户端对拍：Dart 与 Kotlin 客户端同时连本地 mock-server 抓包比对，作为协议断言失败的首选定位手段 (src: 用户, 2026-11-11 拍板)
- [ ] [2026-11-11] (风险) (层:L2) (重:重) P2｜双轨期 SQLite 并发写管控：WAL + busy_timeout=5000，Kotlin 存储层严禁改 Schema（数据损坏不可逆） (src: ai, 评估 R3)
- [ ] [2026-11-15] (风险) [long] (层:L1) (重:轻) P3｜AndroidSecretStore 加密文件备份恢复场景观察（仪器测试已验首启建库/MasterKey/往返/重开持久化 2026-11-15；adb backup 已弃用不可机械验，随日常使用/换机观察异常即回轮） (src: ai, 消标轮残留)
- [ ] [2026-11-15] (风险) [long] (层:L1) (重:轻) P3｜AndroidTimeProvider Doze 深睡 TIME_TICK 延迟 + TIME_CHANGED/TIMEZONE_CHANGED 实机触发观察（仪器测试已验 TIME_TICK 分钟边界送达 2026-11-15；受保护广播不可仪器伪造，随日常使用观察） (src: ai, 消标轮残留)
- [ ] [2026-11-15] (功能) (层:L2) (重:轻) P5｜协同存量重置执行（D11 C 案拍板 2026-11-15）：切包后首次启动协同面走重登录/重注册引导；本地 collab 密文族随 identity 作废不迁移；发布说明留痕 (src: 用户, D11 裁决)
- [ ] [2026-11-11] (环境) (层:L1) (重:中) P3｜后台服务规格落地：foregroundServiceType + 对应权限 + POST_NOTIFICATIONS 运行时申请 + SCHEDULE_EXACT_ALARM + 电池白名单引导 + 规避 Android 15 dataSync 6 小时配额（改 specialUse 或 connectedDevice） (src: 用户, 2026-11-11 定案)
- [ ] [2026-11-11] (测试) (层:L3) (重:中) P4｜P5 后黄金向量来源切换准备：新命令期望值人工审阅签字闸门 + 每命令至少一条边界用例与一条拒绝码用例 + 拒绝码变更走跨仓评审 (src: 用户, 2026-11-11 定案)
- [ ] [2026-11-11] (功能) (层:L4) (重:中) P4｜丢失点 #8：屏幕边缘 24dp 系统手势保留区 + 嵌套浮层 PredictiveBackHandler/BackHandler 逐层压栈消费（禁止透传页面级返回） (src: 用户, 2026-11-11 拍板)
- [ ] [2026-11-11] (功能) (层:L4) (重:中) P4｜丢失点 #9：滚动偏移与浮层展开态走 rememberSaveable，核心编辑暂存态收敛 SavedStateHandle (src: 用户, 2026-11-11 拍板)
- [ ] [2026-11-11] (文档) (层:L4) (重:轻) P4｜Prompt 模板库三套：生成通道（规范+tokens+截图，不给 Flutter 实现体）/ 校验通道（行为清单）/ 禁止清单七项 (src: 用户, 2026-11-11 采纳 §9.1)
- [ ] [2026-11-11] (测试) (层:L4) (重:重) P4｜像素 diff 验收 + 手势对拍脚本（与纯逻辑测试期望值逐条一致；管线基建见「像素 diff 管线」条目） (src: 用户, 2026-11-11 拍板)（2026-11-17 三轮跑批毕：采集器缺口两件修复（页名对位+plan 族参数路由+open_overlay 原生通道；relay CLEARTEXT=debug cleartext 放行+RELAY_BASE_URL 回环注入+adb reverse 18080）冒烟 relay_login LOGGED_IN ✓；介质统一转正后基线=原生介质 58 组（Flutter 介质 /tmp/baseline-ref 留档参考）；确定性对拍 57/58 逐字节同（my_qr_S2 QR TTL 时效 5.1% 设计豁免）；tap_node 绕行实证=input tap 坐标驱动 UI 响应有效（快记 FAB 唤起 41.9% 像素变化）；**剩余清账=日常回归消费（重采 vs 基线 diff 跑批，管线就绪）+手势对拍脚本与纯逻辑期望值逐条核对**） ｜ 验收: 重采 diff 跑批全绿+签字
- [ ] [2026-11-11] (环境) (层:L1) (重:轻) P5｜内部 dogfood 构建隔离：独立 applicationId（app.shiguang.shiguang.dogfood）+ 独立 SQLite 文件，严禁与正式环境库共写 (src: 用户, 2026-11-11 拍板)
- [ ] [2026-11-14] (优化) (层:L2) (重:轻) P5｜迁移后 Day-2 治理：Consensus ADD_SLOT 重复候选去重（2026-11-14 拍板⑥：P0 固化现状不去重，votes 按 slotId 索引功能无危害；迁移完成后收敛数据面重复） (src: 用户, 2026-11-14 FSM 边界拍板)
- [ ] [2026-11-15] (功能) (层:L3) (重:轻) P4 挂账随行｜①挂载 sheet 唤起（分享入册后 showFactMountSheet 对位）随浮层族轮；②MCP relay 传输装配（McpController._startRelay 对位）随 relay 传输族轮（D10 四批）；③像素基线缺 mcp S2+app_gate 组随基线收尾轮 (src: ai, N8c 施工轮)

## T4 协作九页施工（::auto 推进面，D27 转正清单执行；合同面=routing_map 21 条+D27 参数化裁决已过，节点=机械执行）

- [ ] [2026-11-16] (风险) [long] (层:L4) (重:轻) P4｜像素基线静态面挂账观察项（manifest 58/66 收口后余量）：FAC_S5-IME（无焦点注入面）/FAC_S6 冲突态（不可静态 seed）/app_gate S1 载入瞬态/settings 族 S1==S2 设计性退化/gallery rejectD==C 视觉等价（后两者 Day-2 观察项）——均不可静态采图或属视觉等价，随手工对拍/Day-2 清算 (src: ai, 基线收口轮)
