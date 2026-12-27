---
memo: todos
format: v3
epic: audit-hardening
---

# audit-hardening · 域内待办
- [ ] [2026-12-27] (修复) (层:L2) (重:轻) 修 deadline 校验恒假：CommandHandler.kt:130 与 ResidualHandler.kt:43 的 tryParseIsoDate()==null 恒 false（函数返回非空 Boolean），改 !tryParseIsoDate；非法 deadline 应拒 INVALID_REQUEST (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L2) (重:轻) 修 tryParseIsoDate(date)!! 两处 NPE（ResidualHandler.kt:1108 reflowDay 直传未预校验日期）：非法日期转 INVALID_REQUEST 不崩溃 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L2) (重:轻) update_fixed_slots 缺 slots 键改拒 INVALID_REQUEST（ScheduleCommands.kt:532 现缺键默认空表静默清空全部固定占用；显式空数组保持合法=清空） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L2) (重:重) delete_plan 落地级联：背景销毁+artifacts detach 未归属池+子计划处置核对 SSOT（现 ShiguangSchema.kt:36/54/75/98 裸 REFERENCES 加 foreign_keys=ON 必抛 SQLiteConstraintException，KDoc 承诺级联未实现）；开工先过方案定稿门 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L2) (重:轻) 修 propose 拒绝明细：ProposeHandler.kt:190 rejectedIdx 声明后从未写入——呼吸律/低电量/填充率对已拒项去重失效、拒绝列表可重复、free_windows 诊断失真 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L2) (重:中) swapBlock 事务化+CAS+字段保留（ResidualHandler.kt:1010-1086 现先删后增无事务，add 失败丢块、label/execution_quality/is_day_spark 丢失、version 归零） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L2) (重:轻) upsertFacts 事务内 CAS 返回值检查（ResidualHandler.kt:804-877 现版本冲突 update 影响 0 行仍报已更新+旧版本号） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L1) (重:中) Binder 补 5s per-call 超时（ShiguangMcpBinderService.kt:75-85 注释宣称 -32000 兜底，全仓 withTimeout 零命中；同步与 F1 路径都要）+ f1Executor onDestroy shutdown (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L1) (重:轻) Binder 日志脱敏：ShiguangMcpBinderService.kt:100/108 直用 android.util.Log 打印终帧片段（日程正文进 Release logcat），换 ShiguangLog 门面 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L1) (重:中) HttpTransport 加固：头部读取循环加条数与长度上限+socket soTimeout+readBody 按 Content-Length 设上限（HttpTransport.kt:95-164 现无界；127.0.0.1 设备级回环本机任意 App 可连，鉴权前即可耗尽 IO 线程） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L1) (重:轻) MCP token 竞态修复：McpController.kt:80-95 enable() 前置 token 就绪（现 token 未落位时鉴权整体放行=无鉴权运行窗口到下次重启） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (环境) (层:L1) (重:轻) Manifest 加固：allowBackup=false+dataExtractionRules（日程库+mcp_token/relay 凭据明文可被备份迁移带走）+死权限清理（FOREGROUND_SERVICE_DATA_SYNC、REQUEST_IGNORE_BATTERY_OPTIMIZATIONS） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (环境) (层:L1) (重:轻) release 签名缺凭据改 fail-fast（build.gradle.kts:79-98 现静默回退 debug 签名→Binder signature 权限拒绑且构建期无告警） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (修复) (层:L1) (重:轻) 更新链完整性：sha256 必填校验（UpdateService.kt:129-131 与 UpdateManifest.kt:76 现可选缺省零校验）+下载大小上限+.part 残留清理+http 源与 cleartext 口径二选一 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L2) (重:中) reflowDay/panicClear 事务化或显式豁免留痕（ResidualHandler.kt:1092-1298 现逐块盲写 version=null、失败静默跳过、KDoc 称批量原子名不副实） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L0) (重:中) ISO 日期校验 5 份拷贝收敛单源（CommandHandler/ResidualHandler/BlockOps/Propose/ScheduleDay 各持一份且行为略异） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L1) (重:轻) TimeProvider 接线：action 层 System.currentTimeMillis 与 LocalDateTime.now 直取收敛（ProposeHandler.kt:358、Housekeeper.kt:43/79、ResidualHandler.kt:429 等；现 TimeProvider 有插座无插头） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L1) (重:轻) wake/sleep 缺省三态统一（ScheduleQueries ?:0、Housekeeper ?:420、ProposeHandler sleep ?:1380 并存，同一时刻不同读面可差一天） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L2) (重:重) ResidualHandler.kt（1337 行全项目最大）按域拆分 Facts/Backgrounds/Reflow/Settings——开工先过 solution-admission 准入；排在 P0 同文件修复完成后 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L4) (重:中) UI 边界批1：TodayViewModel.repo 收回 VM（TodayViewModel.kt:89 公开仓储+NowNextCard 直连）+WeekView/MonthView 裸 JsonObject 换类型化模型（现每次重组重复解析） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L4) (重:中) UI 加固批2：壳层 8 个浮层态 rememberSaveable（ShiguangAppShell.kt:154-177 违自家丢失点#9 契约）+全 UI !! 清理 20+ 处+TodayViewModel.kt:235-249 批量命令吞错补用户反馈+busy 门禁 try/finally（TieredConfirmCard.kt:67-74） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L4) (重:中) UI 加固批3：LazyColumn 补 key（collab 域索引键删步有错位风险）+MyQrPage 720x720 主线程像素循环后台化+电量档与 24dp 周块触控补 48dp+Week/Month/Timeline 无障碍语义 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (文档) (层:L1) (重:中) 重建 docs/project/index.md 为 Kotlin 落点表（现全表仍指 lib/ Dart 路径，P5 后失效）+SSOT 勘误三处（工具面十个定格→实际 14、§12 stdio-bridge 残留删除、suggest_user_setting/identity_prompt/nav_auto_hide/自更新栈/debug 走查基建补登记）+AGENTS 与 skill 描述残留；docs-lint 门禁 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (测试) (层:L2) (重:轻) P0 修复各补红→绿回归测试+propose 拒绝明细路径测试覆盖（rejectedIdx 缺陷恰证明该路径零覆盖） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (功能) (层:L2) (重:重) 拍板管家浮出面立项：晨间 digest/孤儿超 7 天自动冷藏/悬空警报/数据巡检（SSOT §8 承诺全树零实现=设计最大空白）；立项先回 SSOT §8 补实现口径再拆解，估 5-8 人日 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (功能) (层:L1) (重:轻) 拍板 today_energy 口径：tool_schemas.json:215 与 McpServer.kt:93 允许 AI 写+日切无重置 vs SSOT §11 手动点选+日切自动重置，二选一回写 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (功能) (层:L1) (重:中) 拍板协同域去留：RELAY_BASE_URL 未注入生产值=功能不可用而设置入口恒显（D27 null 不显示入口未落实）；生产化加门禁或入口隐藏降级 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (优化) (层:L2) (重:中) 物理挤压自动 reflow 挂接（现 reflow_day 仅电量降档与手动触发；SSOT §11 水流模型要求 place/shift 挤压触发链）——依附管家浮出面或独立小切片 (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (风险) [long] (层:L1) (重:轻) R8 首启后 release 真机冒烟未过前不发布（proguard-rules.pro UNCERTAIN 注记，发布闸门靠纪律不靠流程） (src: ai, 全项目评估 2026-12-27)
- [ ] [2026-12-27] (风险) [long] (层:L1) (重:轻) 密钥安全区迁移 D11 已执行（MSK 作废重登录/重注册）——观察首启未登录态引导与 Keystore 损坏恢复场景 (src: ai, 全项目评估 2026-12-27)
