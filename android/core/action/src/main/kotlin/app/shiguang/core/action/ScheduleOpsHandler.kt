package app.shiguang.core.action

import app.shiguang.core.model.LocalClock
import app.shiguang.core.model.ScheduleBlock
import app.shiguang.core.model.ScheduleDay
import app.shiguang.core.model.SettingsKeys
import app.shiguang.core.model.toSqlValues
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 日程操作域命令处理器（audit-hardening B5 自 ResidualHandler 按域拆分——机械搬运零逻辑
 * 改动）：三 human 命令（quick_note_draft/place_block/retro_log）+ swap_block/reflow_day/
 * panic_clear（N5.5 原生化，swap/reflow/panic 桥桩退役）。命令形状/API 面零变更。
 */
internal class ScheduleOpsHandler(private val repo: BridgeRepositoryPort) {

    private suspend fun requireBlock(id: String): JsonObject =
        repo.blockById(id) ?: throw ActionException("块不存在：id=$id", ActionErrorCode.NOT_FOUND)

    private suspend fun requirePlan(id: String): JsonObject =
        repo.planById(id) ?: throw ActionException("计划不存在：id=$id", ActionErrorCode.NOT_FOUND)

    private fun tryIso(s: String): Boolean {
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) return false
        return try {
            java.time.LocalDate.of(s.substring(0, 4).toInt(), s.substring(5, 7).toInt(),
                s.substring(8, 10).toInt()).toString() == s
        } catch (_: Exception) { false }
    }

    // ---- quick_note_draft（human-only，三字段整体覆写；text 空=清除）----------------

    suspend fun quickNoteDraft(cmd: ScheduleCommand.QuickNoteDraft): CommandResult {
        val text = cmd.text.trim()
        if (text.isBlank()) {
            repo.settingsClear("quick_note_draft_text")
            repo.settingsClear("quick_note_draft_important")
            repo.settingsClear("quick_note_draft_deadline")
            return CommandResult(op = cmd.op, note = "草稿已清除")
        }
        repo.settingsSet(buildJsonObject {
            put("quick_note_draft_text", text)
            put("quick_note_draft_important", if (cmd.importance) "1" else "0")
        })
        if (cmd.deadline == null) {
            repo.settingsClear("quick_note_draft_deadline")
        } else {
            repo.settingsSet(buildJsonObject { put("quick_note_draft_deadline", cmd.deadline) })
        }
        return CommandResult(op = cmd.op, note = "草稿已暂存")
    }

    // ---- place_block（human 放行通道：校验刻度不对称——只拦起止非法）---------------

    suspend fun placeBlock(cmd: ScheduleCommand.PlaceBlock): CommandResult {
        if (!tryIso(cmd.date)) {
            throw ActionException("date 非法：${cmd.date}（须 yyyy-MM-dd）", ActionErrorCode.INVALID_REQUEST)
        }
        if (cmd.startMin < 0 || cmd.startMin > 1439 || cmd.endMin < 1 || cmd.endMin > 1440) {
            throw ActionException("起止越界（start 0..1439 / end 1..1440）", ActionErrorCode.INVALID_REQUEST)
        }
        if (cmd.startMin == cmd.endMin) {
            throw ActionException("零长块：start == end", ActionErrorCode.INVALID_REQUEST)
        }
        if (cmd.planId != null) requirePlan(cmd.planId)
        val values = buildJsonObject {
            put("date", cmd.date)
            put("start_min", cmd.startMin)
            put("end_min", cmd.endMin)
            cmd.planId?.let { put("plan_id", it) }
            cmd.label?.let { put("label", it) }
            put("source", "human")
            put("status", "confirmed")
        }
        val b = repo.addBlock(values)
        return CommandResult(op = cmd.op, targetId = b["id"]?.jsonPrimitive?.contentOrNull,
            snapshot = b, note = "已放入日程（自己排的事项，AI 会绕行）")
    }

    // ---- retro_log（逆向记账：事实通道豁免排程校验，凡真实专注全部承认）------------

    suspend fun retroLog(cmd: ScheduleCommand.RetroLog): CommandResult {
        if (!tryIso(cmd.date)) {
            throw ActionException("date 非法：${cmd.date}", ActionErrorCode.INVALID_REQUEST)
        }
        if (cmd.startMin < 0 || cmd.startMin > 1439 || cmd.endMin < 1 || cmd.endMin > 1440) {
            throw ActionException("起止越界", ActionErrorCode.INVALID_REQUEST)
        }
        if (cmd.startMin == cmd.endMin) {
            throw ActionException("零长块", ActionErrorCode.INVALID_REQUEST)
        }
        if (cmd.planId != null) requirePlan(cmd.planId)
        val q = cmd.executionQuality
        if (q != null && q != "full" && q != "spark") {
            throw ActionException("execution_quality 非法：$q（full/spark）", ActionErrorCode.INVALID_REQUEST)
        }
        val values = buildJsonObject {
            put("date", cmd.date); put("start_min", cmd.startMin); put("end_min", cmd.endMin)
            cmd.planId?.let { put("plan_id", it) }
            cmd.label?.let { put("label", it) }
            put("source", "human"); put("status", "done")
            put("execution_quality", q ?: "full")
        }
        val b = repo.addBlock(values)
        return CommandResult(op = cmd.op, targetId = b["id"]?.jsonPrimitive?.contentOrNull,
            snapshot = b, note = "已补记入账（事实通道，豁免排程校验；凡真实专注全部承认）")
    }

    // ---- swap_block（换乘——候选池=light/anywhere 未排期计划，时长相近优先）-----------

    suspend fun swapBlock(cmd: ScheduleCommand.SwapBlock): CommandResult {
        val b = requireBlock(cmd.id)
        val pinned = (b["pinned"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (pinned) {
            throw ActionException("pinned 块不可换乘（硬行程不是疲劳问题）", ActionErrorCode.FORBIDDEN)
        }
        val status = (b["status"] as? JsonPrimitive)?.contentOrNull ?: ""
        if (status in setOf("done", "archived", "melted")) {
            throw ActionException("终态块不可换乘（当前 $status）", ActionErrorCode.INVALID_REQUEST)
        }
        // CAS（对齐 postpone 口径）：expectedVersion 显式给出时必须匹配当前版本
        if (cmd.expectedVersion != null && cmd.expectedVersion != ((b["version"] as? JsonPrimitive)?.longOrNull ?: 0L)) {
            throw ActionException(
                "版本冲突：swap_block 已被其他端修改（expected_version 不匹配）",
                ActionErrorCode.VERSION_CONFLICT,
                data = buildJsonObject {
                    put("code", "version_conflict")
                    put("latest", b)
                },
            )
        }
        val candidates = swapCandidatesFor(b)
        if (cmd.targetPlanId != null) {
            val picked = candidates.filter { it.id == cmd.targetPlanId }
            if (picked.isEmpty()) {
                throw ActionException(
                    "指定候选不在可换乘池中（须为 light/anywhere 且未被排期）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            return applySwap(b, picked.first())
        }
        if (candidates.isEmpty()) {
            throw ActionException(
                "愿望池没有可换乘的轻松事（light/anywhere 且未被排期）",
                ActionErrorCode.INVALID_REQUEST,
                hint = "先往清单里存几件 5 分钟就能做的琐事，疲惫时才有得换",
            )
        }
        return applySwap(b, candidates.first())
    }

    private fun jsonToPlans(raw: kotlinx.serialization.json.JsonElement): List<app.shiguang.core.model.Plan> =
        (raw as? JsonArray)?.filterIsInstance<JsonObject>()?.map { app.shiguang.core.model.Plan.fromMap(it) }
            ?: emptyList()

    /** 换乘候选（Dart swapCandidatesFor 逐字）：待安排池中 light/anywhere 的计划，时长相近优先。 */
    private suspend fun swapCandidatesFor(b: JsonObject): List<app.shiguang.core.model.Plan> {
        val block = ScheduleBlock.fromMap(b)
        val span = ScheduleDay.spanMinutes(block.startMin.toInt(), block.endMin.toInt())
        val anchor = ScheduleDay.tryParseIsoDate(block.date)!!
        val busyPlans = jsonToBlocks(
            repo.blocksInRange(
                ScheduleDay.isoDate(anchor.minusDays(365)),
                ScheduleDay.isoDate(anchor.plusDays(30)),
            ),
        ).mapNotNull { it.planId }.toSet()
        return jsonToPlans(repo.listPlans())
            .filter { it.id != null && it.id !in busyPlans }
            .filter { it.energyLevel == app.shiguang.core.model.Plan.ENERGY_LIGHT }
            .filter { it.toolRequired == app.shiguang.core.model.Plan.TOOL_ANYWHERE }
            .sortedBy { it.estimate?.let { e -> kotlin.math.abs(e - span) } ?: Long.MAX_VALUE }
    }

    private suspend fun applySwap(b: JsonObject, candidate: app.shiguang.core.model.Plan): CommandResult {
        val id = (b["id"] as? JsonPrimitive)?.contentOrNull!!
        val old = ScheduleBlock.fromMap(b)
        val now = System.currentTimeMillis()
        // 单事务重建（audit-hardening A5）：delete+insert 原子——中途失败整体回滚不丢原块；
        // 块级字段（label/execution_quality/is_day_spark/is_celebration/postpone_count）随行保留。
        val nb = repo.transaction { txn ->
            txn.delete("schedule_blocks", where = "id = ?", args = listOf(id))
            val block = ScheduleBlock(
                id = repo.newId(),
                date = old.date,
                startMin = old.startMin,
                endMin = old.endMin,
                planId = candidate.id,
                label = old.label,
                source = old.source,
                pinned = false,
                status = old.status,
                postponeCount = old.postponeCount,
                executionQuality = old.executionQuality,
                isDaySpark = old.isDaySpark,
                isCelebration = old.isCelebration,
                createdAt = now,
                updatedAt = now,
                version = 0,
            )
            txn.insert("schedule_blocks", block.toMap())
            block.toMcpJson()
        }
        return CommandResult(
            op = "swap_block",
            targetId = nb["id"]?.jsonPrimitive?.contentOrNull,
            snapshot = nb,
            data = buildJsonObject {
                put("swapped_out", id)
                put("swapped_in", candidate.id!!)
            },
            note = "已换乘「${candidate.title}」，原任务已放回清单待安排",
        )
    }

    // ---- reflow_day（水流模型确定性重算，human 专属；N5.5 原生化——D18 清单转正）----

    suspend fun reflowDay(cmd: ScheduleCommand.ReflowDay): CommandResult {
        val raw = repo.settingsAll().toStringMap()
        if (!SettingsKeys.initialized(raw)) {
            throw ActionException(
                "settings 未初始化：缺少作息边界（wake_time/sleep_time）",
                ActionErrorCode.SETTINGS_MISSING,
            )
        }
        val wake = SettingsKeys.intOf(raw, SettingsKeys.WAKE_TIME)!!
        val sleep = SettingsKeys.intOf(raw, SettingsKeys.SLEEP_TIME)!!
        val sleepAdj = if (sleep <= wake) sleep + 1440 else sleep
        val energy = raw["today_energy"] ?: "normal"
        if (energy != "low") {
            return CommandResult(op = cmd.op, note = "当前电量非低档，无需降档重算")
        }
        val date = cmd.date ?: ScheduleDay.isoDate(ScheduleDay.scheduleDayOf(LocalClock.now(), wake))
        if (cmd.date != null && ScheduleDay.tryParseIsoDate(date) == null) {
            throw ActionException("date 非法：${cmd.date}（须 yyyy-MM-dd）", ActionErrorCode.INVALID_REQUEST)
        }
        // 例外日（漫游）：fixed 全空（无固定占用墙；Dart suspended 分支镜像）
        val suspended = SettingsKeys.coversException(raw, date)
        val fixedOnDate = if (suspended) emptyList() else slotsOfJson(repo.fixedSlotsForDate(date)["on_date"])
        val fixedSpillover = if (suspended) emptyList() else slotsOfJson(repo.fixedSlotsForDate(date)["spillover"])
        val blocks = jsonToBlocks(repo.blocksOnDate(date))
        val occupied = buildList {
            for (b in blocks) {
                if (b.pinned || b.source == ScheduleBlock.SOURCE_HUMAN) {
                    val s = b.startMin.toInt()
                    add(Pair(s, s + ScheduleDay.spanMinutes(s, b.endMin.toInt())))
                }
            }
            for (s in fixedOnDate) {
                add(Pair(s.startMin, if (ScheduleDay.crossesMidnight(s.startMin, s.endMin)) 1440 else s.endMin))
            }
            for (s in fixedSpillover) add(Pair(0, s.endMin))
        }
        val available = ScheduleDay.freeMinutesIn(wake, sleepAdj, occupied)
        val budget = available * FILL_RATE_LOW_ENERGY_PERCENT / 100

        // 可降档 AI 块（非 pinned、非庆祝、活跃态）；牺牲顺序=开始时间靠后者最先
        val plans = HashMap<String, JsonObject?>()
        val movable = blocks.filter {
            it.source == ScheduleBlock.SOURCE_AI && !it.pinned && !it.isCelebration &&
                (it.status == ScheduleBlock.STATUS_PROPOSED || it.status == ScheduleBlock.STATUS_CONFIRMED)
        }.sortedByDescending { it.startMin }
        for (b in movable) {
            b.planId?.takeIf { it !in plans }?.let { plans[it] = repo.planById(it) }
        }

        var sparked = 0
        var meltedCount = 0
        val sparkedIds = mutableListOf<String>()
        val meltedIds = mutableListOf<String>()
        val actions = mutableListOf<Pair<String, JsonObject>>()
        val movableArr = movable.toMutableList()
        fun totalOf(list: List<ScheduleBlock>): Int =
            list.sumOf { ScheduleDay.spanMinutes(it.startMin.toInt(), it.endMin.toInt()) }

        // 决策环纯内存贪心（牺牲顺序=开始时间靠后者最先）——落库集中在下方单事务
        for (i in movableArr.indices) {
            val alive = movableArr.filter { it.status != "melted" }
            if (totalOf(alive) <= budget) break
            val b = movableArr[i]
            val plan = b.planId?.let { plans[it] }
            val minViable = plan?.get("min_viable_action")?.let { (it as? JsonPrimitive)?.contentOrNull }
            val span = ScheduleDay.spanMinutes(b.startMin.toInt(), b.endMin.toInt())
            if (span > SPARK_MAX_MINUTES && !minViable.isNullOrEmpty()) {
                // 二级阻尼：压为火种（min_viable_action 核心动作，15 分钟刻度）
                actions.add(b.id!! to buildJsonObject {
                    put("end_min", normEnd(b.startMin.toInt() + SPARK_MAX_MINUTES))
                    put("execution_quality", ScheduleBlock.QUALITY_SPARK)
                })
                sparked++
                sparkedIds.add(b.id!!)
                movableArr[i] = withSpan(b, SPARK_MAX_MINUTES, melted = false)
            } else {
                // 三级阻尼：溢出 melted 蒸发回池（非核心最先；火种靠后兜底）
                actions.add(b.id!! to buildJsonObject { put("status", "melted") })
                meltedCount++
                meltedIds.add(b.id!!)
                movableArr[i] = withSpan(b, 0, melted = true)
            }
        }
        // 单事务落库（audit-hardening B1）：原逐块盲写 version=null+失败静默跳过改为
        // 原子批量——中途任一失败整体回滚，「确定性重算」名副其实。
        val nowMs = System.currentTimeMillis()
        repo.transaction { txn ->
            for ((id, values) in actions) {
                val set = values.entries.joinToString(", ") { "${it.key} = ?" } +
                    ", version = version + 1, updated_at = ?"
                txn.rawUpdate(
                    "UPDATE schedule_blocks SET $set WHERE id = ?",
                    values.toSqlValues().values.toList() + listOf<Any?>(nowMs, id),
                )
            }
        }
        return CommandResult(
            op = cmd.op,
            data = buildJsonObject {
                put("date", date)
                put("budget_minutes", budget)
                put("sparked", JsonArray(sparkedIds.map { JsonPrimitive(it) }))
                put("melted", JsonArray(meltedIds.map { JsonPrimitive(it) }))
            },
            note = "降档重算完成：$sparked 项切 5 分钟启动版，$meltedCount 项暂缓放回清单" +
                "（检测到身体电量低，今日任务自动顺延，不产生任何惩罚）",
        )
    }

    // ---- panic_clear（现实熔断，human 专属批量原子；N5.5 原生化——D18 清单转正）----

    suspend fun panicClear(cmd: ScheduleCommand.PanicClear): CommandResult {
        val raw = repo.settingsAll().toStringMap()
        if (!SettingsKeys.initialized(raw)) {
            throw ActionException(
                "settings 未初始化：缺少作息边界（wake_time/sleep_time）",
                ActionErrorCode.SETTINGS_MISSING,
            )
        }
        val wake = SettingsKeys.intOf(raw, SettingsKeys.WAKE_TIME)!!
        val sleep = SettingsKeys.intOf(raw, SettingsKeys.SLEEP_TIME)!!
        val sleepAdj = if (sleep <= wake) sleep + 1440 else sleep
        val date = ScheduleDay.isoDate(ScheduleDay.scheduleDayOf(LocalClock.now(), wake))
        val nowMin = cmd.nowMin?.toInt() ?: ScheduleDay.minutesOfDay(LocalClock.now())
        val targets = jsonToBlocks(repo.blocksOnDate(date))
            .filter {
                it.source == ScheduleBlock.SOURCE_AI && !it.pinned &&
                    (it.status == ScheduleBlock.STATUS_PROPOSED || it.status == ScheduleBlock.STATUS_CONFIRMED) &&
                    it.startMin > nowMin
            }
            .sortedBy { it.startMin }
        if (targets.isEmpty()) {
            return CommandResult(op = cmd.op, note = "今天剩余没有需要熔断的 AI 安排")
        }
        when (cmd.mode) {
            "clear_remaining" -> {
                val nowMs = System.currentTimeMillis()
                val melted = mutableListOf<String>()
                // 单事务批量熔断（audit-hardening B1）：中途冲突整体回滚，不再部分落地
                repo.transaction { txn ->
                    for (b in targets) {
                        val rows = txn.rawUpdate(
                            "UPDATE schedule_blocks SET status = ?, version = version + 1, updated_at = ? WHERE id = ? AND version = ?",
                            listOf("melted", nowMs, b.id, b.version),
                        )
                        if (rows == 0) throw blockConflict(cmd.op, b.id!!)
                        melted.add(b.id!!)
                    }
                }
                return CommandResult(
                    op = cmd.op,
                    note = "已把 ${targets.size} 项放回清单待安排（无痕，零心理负债）",
                    data = buildJsonObject { put("melted", JsonArray(melted.map { JsonPrimitive(it) })) },
                )
            }
            "push_2h" -> {
                val fixed = repo.fixedSlotsForDate(date)
                val walls = buildList {
                    for (b in jsonToBlocks(repo.blocksOnDate(date))) {
                        if ((b.source == ScheduleBlock.SOURCE_HUMAN || b.pinned) &&
                            b.status != "melted" &&
                            b.status != "archived"
                        ) {
                            add(Pair(b.startMin.toInt(), b.endMin.toInt()))
                        }
                    }
                    for (s in slotsOfJson(fixed["on_date"])) add(Pair(s.startMin, s.endMin))
                    for (s in slotsOfJson(fixed["spillover"])) add(Pair(kotlin.math.max(0, s.startMin), s.endMin))
                }
                for (b in targets) {
                    val ns = b.startMin.toInt() + 120
                    val ne = b.endMin.toInt() + 120
                    if (ns < wake || ne > sleepAdj) {
                        throw ActionException(
                            "后移 2 小时会越出今日作息边界（${clockOf(ns)}–${clockOf(ne)}），试试「全清空」",
                            ActionErrorCode.INVALID_REQUEST,
                        )
                    }
                    for ((ws, we) in walls) {
                        if (ws < ne && ns < we) {
                            throw ActionException(
                                "后移 2 小时会撞 ${clockOf(ws)}–${clockOf(we)} 的手动安排或固定占用",
                                ActionErrorCode.INVALID_REQUEST,
                                hint = "可先对单项用「改时间」微调",
                            )
                        }
                    }
                }
                val nowMs = System.currentTimeMillis()
                val moved = mutableListOf<String>()
                // 单事务批量后移（audit-hardening B1）：中途冲突整体回滚，不再部分落地
                repo.transaction { txn ->
                    for (b in targets) {
                        val rows = txn.rawUpdate(
                            "UPDATE schedule_blocks SET start_min = ?, end_min = ?, postpone_count = ?, version = version + 1, updated_at = ? WHERE id = ? AND version = ?",
                            listOf(b.startMin + 120, b.endMin + 120, b.postponeCount + 1, nowMs, b.id, b.version),
                        )
                        if (rows == 0) throw blockConflict(cmd.op, b.id!!)
                        moved.add(b.id!!)
                    }
                }
                return CommandResult(
                    op = cmd.op,
                    note = "已把 ${targets.size} 项整体后移 2 小时",
                    data = buildJsonObject { put("moved", JsonArray(moved.map { JsonPrimitive(it) })) },
                )
            }
            else -> throw ActionException(
                "未知 mode：${cmd.mode}",
                ActionErrorCode.INVALID_REQUEST,
                hint = "可选 clear_remaining / push_2h",
            )
        }
    }

    // ---- reflow/panic 内部件（N5.5） ──────────────────────────────────────────

    /** 两命令共用的 envelope 常量（Dart rules.dart 10/21 逐值）。 */
    private val FILL_RATE_LOW_ENERGY_PERCENT = 25
    private val SPARK_MAX_MINUTES = 15

    private fun clockOf(min: Int): String = "%02d:%02d".format(min / 60, min % 60)

    private fun normEnd(end: Int): Int = if (end > 1440) end - 1440 else end

    private fun jsonToBlocks(raw: kotlinx.serialization.json.JsonElement): List<ScheduleBlock> =
        (raw as? JsonArray)?.filterIsInstance<JsonObject>()?.map { ScheduleBlock.fromMap(it) } ?: emptyList()

    private fun withSpan(b: ScheduleBlock, span: Int, melted: Boolean): ScheduleBlock = b.copy(
        endMin = b.startMin + span,
        status = if (melted) "melted" else b.status,
        executionQuality = ScheduleBlock.QUALITY_SPARK,
        version = b.version + 1,
    )

    private suspend fun blockConflict(op: String, id: String): ActionException {
        val fresh = repo.blockById(id)
        return ActionException(
            "版本冲突：$op 已被其他端修改",
            ActionErrorCode.VERSION_CONFLICT,
            hint = "直接在 latest 快照上合并重试",
            data = fresh?.let {
                buildJsonObject {
                    put("code", "version_conflict")
                    put("latest", it)
                }
            },
        )
    }

    private fun JsonObject.toStringMap(): Map<String, String> =
        entries.associate { (k, v) -> k to (v as? JsonPrimitive)?.contentOrNull.orEmpty() }
}
