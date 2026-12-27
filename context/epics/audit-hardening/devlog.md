---
dev-loop: devlog
format: v1
epic: audit-hardening
total-merged: 0
last-merge: none
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-12-27] [变更]: A1 修 deadline 校验恒假：CommandHandler.kt:130 与 ResidualHandler.kt:43 的 tryParseIsoDate()==null（非空 Boolean 比较，恒假）改 !tryParseIsoDate；reflowDay 显式非法 date 由 !! NPE 改拒 INVALID_REQUEST 并移除死变量 parsedDate（ResidualHandler.kt:1108）——垃圾日期不再静默入库/崩溃
- [2026-12-27] [验证]: DeadlineValidationTest 3 例红→绿 + toolbox run arch-guard 8 条过 + cd android && ./gradlew test 全绿
- [2026-12-27] [变更]: A1 交付线拦截 HEAD 既有红：tool_schemas.json 剥离 14 处 raw _meta.goodhub.visibility（4409271 引入，同提交的契约钉子 ToolVisibilityDeclarationTest 自红）——可见性声明单源回归 NativeToolFace.SHARED_TOOLS 注入，写工具恢复 default-deny PRIVATE，读工具经注入保持 shared；金样向量零 _meta 覆盖不受影响
- [2026-12-27] [验证]: :core:mcp:test 转绿 + 全量 test 全绿（BUILD SUCCESSFUL）
- [2026-12-27] [变更]: A2 修 update_fixed_slots 缺 slots 键静默清空：codec 缺键/显式 null 由缺省 JsonArray(emptyList()) 改拒 INVALID_REQUEST（附 hint 指引显式 [] 清空）——整单原子替换不再因一次误用清空全部固定占用，显式空数组合法性保持（设计「空表合法」）
- [2026-12-27] [验证]: UpdateFixedSlotsGuardTest 2 例红→绿（显式空数组守卫恒绿）+ toolbox run arch-guard 8 条过 + 全量 test 全绿
- [2026-12-27] [变更]: A4 修 propose rejectedIdx 拒绝明细失真：reject() 真实写入 rejectedIdx（index>=0，实例集随 propose 清零）——④呼吸律/⑤低电量不再重复拒绝已拒项，⑥填充率 aiTotal 不再计入已拒块（重叠块时长双重计入曾致填充率拒绝误触发、拒绝明细与 free_windows 诊断失真）；整单拒兜底不变
- [2026-12-27] [验证]: ProposeRejectedIdxTest 2 例红→绿 + toolbox run arch-guard 8 条过 + 全量 test 全绿
- [2026-12-27] [变更]: A5 修 swapBlock 与 upsertFacts 写面：①swapBlock 接上 SwapBlock.expectedVersion CAS（对齐 postpone 口径，冲突携 latest 快照）②applySwap 先删后增改单事务重建（模型构造+toMap，delete+insert 原子，中途失败整体回滚不丢原块）③新块保留块级字段 label/execution_quality/is_day_spark/is_celebration/postpone_count（原只带 6 键全丢）④upsertFacts 事务内 CAS 影响行数核对（0 行即 VERSION_CONFLICT 触发回滚，不再静默伪装已更新）——备注：swap 事务原子性与 upsertFacts 行数核对均为 JVM 单线程不可注入竞争的防御面，红测覆盖 swap 字段/CAS 两面，原子性行靠 transaction 包裹+全量回归守护
- [2026-12-27] [验证]: SwapBlockGuardTest 2 例红→绿 + toolbox run arch-guard 8 条过 + 全量 test 全绿
- [2026-12-27] [变更]: A7 回环面三道限额+token 竞态：①serve 头循环加条数(≤100)与单行长度(≤16K)双上限，超限 431 ②Content-Length 超 1MB 在读体前拒 413——不再按声明值无界分配 CharArray ③每连接 soTimeout（默认 10s，构造可注入）防慢速连接永久占死 IO 线程 ④McpController.enable token 就绪前置——restore 异步未落位时曾以 null token 启动传输致鉴权整体放行（无鉴权运行窗口）；新增 413/431 reason phrase 与限额常量。过程注记：同文件多 safe-patcher 补丁并行提交竞争出 0 匹配假阴性，大锚块失败拆两小锚块后成功（根因未定位，字节级诊断无异常）——后续同文件补丁一律串行
- [2026-12-27] [验证]: HttpTransportTest 4 例红→绿（413/431/soTimeout/token 竞态；413 用例红期请求形状缺头部终止空行当轮修正）+ McpControllerTest 存量 13 例不受扰 + toolbox run arch-guard 8 条过 + 全量 test 全绿
- [2026-12-27] [变更]: A6 Binder per-call 5s 预算+脱敏+worker 生命周期：①抽取 BinderCallBudget 预算单元（withTimeout 超预算 -32000/McpRpcError 原码透传/异常 -32603；budgetMs 测试可注入，生产 5000ms）——原 Service 双路径 runBlocking 零超时，挂起调用可无限占死 Binder 线程、F1 worker 卡死则终帧永不推 ②Service 同步+F1 双路径接线预算单元，错误帧单源化（companion errorJson 删除，McpRpcError import 移除）③日志脱敏：emitTerminalFrame 帧正文（take 200/80）全部出局改 ShiguangLog 门面（[DEGRADE][terminal_no_sink] 事件码，Release 只留码+事件 ID；F1 dispatch 日志同迁）④onDestroy 补 f1Executor.shutdownNow()——泄漏线程悬挂挂起调用收口。备注：Service 类本体 Android 桩化不可 JVM 实例化，接线正确性靠编译+全量回归+release 冒烟兜底，JVM 红绿覆盖在预算单元语义层
- [2026-12-27] [验证]: BinderCallBudgetTest 4 例红→绿（红相两形态如实记录：①org.json JVM 桩化不可测→错误帧改 kotlinx 构造 ②无超时时慢调用原帧透传非 JSON→runCatching 收敛）+ arch-guard 8 条过 + 全量 test 过（NowNextSpecTest 已知 flaky 单独复跑绿，与 hci 期同形）+ release 冒烟：assembleProdRelease R8 签名包装 emulator-5554 冷启动 pid 存活 FATAL=0 Binder TAG 零输出
- [2026-12-27] [变更]: A8 Manifest 加固+签名 fail-fast：①allowBackup=false（本地台账隐私面禁系统云备份/adb backup 提取）②死权限撤除×2——REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 零代码引用（fgs_housekeeper.md 权限族行留痕「电池白名单引导未接线，接线时随设置页补回」）、FOREGROUND_SERVICE_DATA_SYNC Flutter 期残留（FGS 已 specialUse 型，flutter_foreground_task 失实注释同步修正）③WAKE_LOCK 显式化（PARTIAL_WAKE_LOCK 代码全程持有，原靠依赖合并带入）④签名 fail-fast 三档：4 键齐→release 签名；部分缺→配置期 GradleException 点名缺项；全缺→仅 -PSHIGUANG_ALLOW_DEBUG_SIGNED_RELEASE 显式回退 debug keystore 并大声告警；SHIGUANG_ENV_FILE 凭据文件可注入。过程注记：safe-patcher 内联参数遇 Kotlin 单引号嵌套 bash 转义炸（引号地狱）→ 按报错后定向修正走 edit_file
- [2026-12-27] [验证]: 合并 Manifest 三项核对（allowBackup=false/死权限残留 0/WAKE_LOCK 1）+ 签名 fail-fast 负测两路（部分缺 exit=1 点名缺项；全缺+release 任务 exit=1 附指引）+ 完整凭据正例=A6 期 assembleProdRelease 既有实证 + docs-lint 过 + arch-guard 8 条过 + 全量 test 过（NowNextSpecTest 已知 flaky 第三次同形，单独复跑绿）
- [2026-12-27] [变更]: A9 更新链加固三件：①sha256 必填化——UpdateManifest.parse 强校验（缺失/非 64 位十六进制即拒），sha256 字段 String?→String 非空，downloadApk 签名必填化（无校验下载路径封死，UpdateViewModel 直传链零改动闭环）②下载上限双闸——Content-Length 预检（声明超限拒于读体前）+ 流式计数闸（无 CL/谎报兜底），MAX_APK_BYTES=256MB，maxApkBytes 构造可注入；失败路径统一 dest.delete()（HTTP 非 200/上限/校验不符/断流不留 .part）③残留清扫——下载前清崩溃遗留 .part，新成品落定后清旧成品（update-<ts>.apk 累积上限=1，无关文件不动）④托管格式文档同步（建议必填→必填）
- [2026-12-27] [验证]: UpdateServiceTest 5 例红→绿（sha256 缺失/格式错/CL 预检/清扫/流式闸 chunked 无 CL）+ 存量 8 例不受扰 + arch-guard 8 条过 + 全量 test 过（NowNextSpecTest 已知 flaky 第四次同形，单独复跑绿）+ self-update.md 托管格式同步 + docs-lint 过
- [2026-12-27] [变更]: A3 delete_plan 级联补全（方案 A+子树整体删除，2026-12-27 用户四段方案定稿）：ResidualHandler.deletePlan 单事务级联——listPlans 全量内存建树递归取子树（叶先删除保 parent_id 自引用 FK）→ 子树内 backgrounds 逐计划销毁（§391 拍板）→ artifacts plan_id→NULL+version+1（§392 拍板）→ blocks plan_id→NULL+version+1 解绑（FK 转可读，§293 熔断同构）→ 计划删除；外键 NO ACTION 护栏保留（否决 DDL CASCADE 裁决不破）；fixed_slots 取证为零引用不涉；API 面零变更（端口/命令形状/工具面不动），CommandResult.data 附 deleted_plans 计数。红相形态如实记录：JDBC 测试库 FK 关闭态下删除成功留孤儿子计划（AssertionError 于子树断言）——真机 FK=ON 下则为 FOREIGN KEY constraint failed 不可读错误，两面均证级联缺失。过程注记：方案稿曾写「复用 §399 ≤3 上限」——落地按删除语义改为全子树递归（§11 留痕行已如实标注）
- [2026-12-27] [验证]: DeletePlanCascadeTest 2 例红→绿（级联四面+无关计划不波及+not_found 钉）+ arch-guard 8 条过 + 全量 test 全绿 + docs-lint 过 + schedule-app.md §11 拍板台账留痕
