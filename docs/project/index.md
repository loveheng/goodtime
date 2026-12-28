---
status: active
updated: 2026-12-27
---

# 拾光 · 功能落点索引（数据）

> 拾光索引数据：代码落点 / 跨域隐式契约（架构债暂无活跃项，清零/新增时按 shiguang-index skill 纪律增设登记）。改前定位查本表；文档明细唯一事实源 = `docs/README.md`，不在本表复制（防双源）。登记纪律与维护协议见 `.agents/skills/shiguang-index/SKILL.md`，表格式机制见全局 `project-index` skill。表随实现增量登记——禁止一次性铺满；**只放「功能 + 落点 + 指针」，施工过程 / 日期叙事 / 即时行数一律不入表**。落点一律 Kotlin 原生（P5 切包终态，Flutter/Dart 已物理退役）。

## 代码落点

| 功能 | 落点 | 备注 |
|---|---|---|
| 实体模型 + 六表 schema（plans/fixed_slots/schedule_blocks/backgrounds/artifacts/app_settings） | `android/core/model/Models.kt` + `ShiguangSchema.kt` | fromMap/toMap 布尔双形态；FK NO ACTION 护栏 + foreign_keys=ON |
| 存储接口与原生仓储（单写队列/事务/CAS/revision 通知） | `android/core/model/SqlStore.kt` + `android/core/action/NativeSqlRepository.kt` | SqlTxn 事务句柄先例=upsertFacts/applySwap/deletePlan |
| 命令协议（sealed 命令 + JSON codec + 严进出口） | `android/core/action/ScheduleCommands.kt` | 缺键拒 INVALID_REQUEST（A2 口径） |
| 唯一写入口（门禁/human-AI 越权/validateDeadline） | `android/core/action/CommandHandler.kt` | **红线**：一切 AI 写操作必经此门，禁绕过直写 repo |
| propose 排程引擎（呼吸律/填充率/拒绝明细 rejectedIdx） | `android/core/action/ProposeHandler.kt` | 全单拒；作息边界 SETTINGS_MISSING 铁律 |
| 块操作（add/update 确认/postpone CAS 范式/checkWalls） | `android/core/action/BlockOpsHandler.kt` | postpone patch+CAS 为全仓 CAS 范式样板 |
| 残余命令面（凭证 upsert_facts/背景/换乘/日切手动/reflow/panic_clear/delete_plan 级联） | `android/core/action/ResidualHandler.kt` | 级联=单事务（§11 A3 行）；B5 拆分候选 |
| 中央管家（日切扫描 missed/melted/Clean Slate + 冷启动幂等 + B11 浮出面派生：orphanDigest/danglingPlans/needsClarification 三查询） | `android/core/action/Housekeeper.kt` + `ScheduleQueries.kt` | last_daily_cut 幂等闸；管家浮出面=纯派生（SSOT §8 实现口径段，B11 拍板）；域间互斥（有子树归悬空域/有未答项归需澄清域，孤儿域只收无排期无子树无未答项） |
| 读入口（get_schedule/get_history/get_settings/水位线） | `android/core/action/ScheduleQueries.kt` | 作息日/例外日/凭证摘要搭载；listPlansRaw 行级直读（updated_at 判龄专用——MCP 快照形不含时间列，golden 向量钉样零波及） |
| 作息日几何 + 作息缺省单源（tryParseIsoDate/跨午夜/clockOf） | `android/core/model/ScheduleDay.kt` + `FixedSlot.kt`（SettingsKeys/DEFAULT_WAKE·SLEEP） | 纯函数域 |
| 时钟端口 + 进程级取时位 | `android/core/model/TimeProvider.kt`（LocalClock） | 库账戳不接（CollabRepository 先例口径） |
| MCP 内核（handleJsonRpc/工具面分发） | `android/core/mcp/McpServer.kt` + `src/main/resources/tool_schemas.json` | schema 声明单源=NativeToolFace |
| MCP 总控（token 持久化/启停/冷启动恢复） | `android/app/.../service/McpController.kt` | enable 前 token 就绪前置（A7） |
| 回环 HTTP 传输（origin/token/三道限额 413·431·soTimeout） | `android/app/.../service/HttpTransport.kt` | 仅 127.0.0.1（adb reverse 调试面） |
| Binder 插件服务（F1 切片/5s per-call 预算） | `android/app/.../ShiguangMcpBinderService.kt` + `BinderCallBudget.kt` | 契约 thirdconnect.md §1.2.2 红线 |
| 前台保活 + 日切闹钟（specialUse FGS/精确闹钟） | `android/app/.../service/ShiguangForegroundService.kt` + `ShiguangAlarmReceiver.kt` | 权限族见 fgs_housekeeper.md |
| 自更新栈（清单/下载双闸/PackageInstaller） | `android/app/.../update/`（UpdateService/UpdateManifest/ApkInstaller/RemoteConfigStore） | sha256 必填；托管格式 docs/guide/self-update.md |
| 天气投影（Open-Meteo 无 key + TTL + 静默降级） | `android/app/.../platform/OkWeatherProvider.kt` | get_schedule 搭载 |
| UI（Compose 壳层三 Tab/日视图/计划详情/协作/更新页） | `android/app/.../ui/`（schedule/plan/collab/update/nav） | 视觉令牌 `ui/theme`/tokens；交互规格 ui-pages |
| 组装根（Manual DI 单容器） | `android/app/.../AppContainer.kt` | LocalClock 插头在此覆写 |
| 日志门面（Release 只留码+事件 ID） | `android/app/.../platform/ShiguangLog.kt` | 帧正文严禁入日志（§9） |

## 跨域隐式契约

- ui-design §4 术语映射 + ui-pages §9 文案清单 ↔ BlockRenderer / 各页字符串（界面文案零黑话，先入表再上屏）。
- SettingsKeys 注册表 ↔ propose 机械校验判据（新增设置键须先注册）。
- suggest_user_setting / identity_prompt（MCP instructions 热更）/ nav_auto_hide（UI 开关）/ 自更新栈 / debug 走查基建（app-debug-bridge 仅 debug 变体）——内外围能力登记齐（B9 勘误补）。

## 业务术语映射（黑话 → 概念/落点）

用户与设计文档使用的领域黑话，读码/读文档前先对表；机制定义正文 = `docs/design/schedule-app.md`，本表只做检索映射：

- **火种**（黄金火种 / `is_day_spark`）——当日黄金时段判定；作息日几何见 `android/core/model/ScheduleDay.kt`
- **金样本**——评审循环固定输入（#4 云南七天=旅行模式全流程）；`docs/design/golden-samples.md`
- **减震器**——排程阻尼机制（拒绝过满日程），schedule-app.md 行为层
- **水流模型**——日程填充的流动隐喻（任务像水流进空槽），schedule-app.md 数据模型；reflow_day 落地件
- **熔断**——连续失败后的保护性停机；管家/propose 判据见 `android/core/action/CommandHandler.kt`；panic_clear=现实熔断键
- **Clean Slate**——日切扫描的清零态（missed/作废静默清空）；`android/core/action/Housekeeper.kt`
- **例外日**——作息日 wake_time 切换/非默认节奏的一天；`SettingsKeys.coversException` + ScheduleQueries
- **护航**——管家对在途计划的守护呈现；schedule-app.md §7 行为层
- **深潜净值**——深度工作时段的净值计量口径，schedule-app.md
- **快记条**——常驻底部的大脑倾倒入口；`android/app/.../ui/`（内容管道 = playbook/dump.md）
- **确认三键**——日视图对 AI 排程提案的人工确认交互；`android/app/.../ui/schedule/`
- **背景（backgrounds / 软上下文）**——计划附带的环境信息层：注入预算 / 过去的背景 / applicable_dates / 日期角标；契约 = `docs/design/background-context-draft.md`
- **随行凭证（artifacts）**——硬事实摄入与挂载展示；契约 = `docs/design/fact-user-relay-draft.md`

## 跨仓复用源

- 拾贝 goodshare：`/home/zzh/app/goodshare`（仓库外，只读参照）；领料清单 = `docs/design/schedule-app.md` §12（2026-10-05 盘点校准版）。
