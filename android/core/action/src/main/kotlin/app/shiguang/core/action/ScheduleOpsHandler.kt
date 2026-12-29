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

    // ---- plan_notes（块绑定说明 v8：说明挂计划层，块按引用共享；删=同事务解绑）----

    suspend fun upsertPlanNote(cmd: ScheduleCommand.UpsertPlanNote): CommandResult {
        if (cmd.content.isBlank()) {
            throw ActionException("content 不能为空", ActionErrorCode.INVALID_REQUEST)
        }
        return if (cmd.id == null) {
            if (cmd.planId == null) {
                throw ActionException("新建说明需要 plan_id（说明挂计划层）", ActionErrorCode.INVALID_REQUEST)
            }
            requirePlan(cmd.planId)
            val row = repo.addPlanNote(buildJsonObject {
                put("plan_id", cmd.planId)
                put("content", cmd.content)
            })
            CommandResult(op = cmd.op, targetId = row["id"]?.jsonPrimitive?.contentOrNull,
                snapshot = row, note = "已新建说明（块按 note_id 引用绑定，多块共享）")
        } else {
            val existing = repo.planNoteById(cmd.id)
                ?: throw ActionException("plan_note ${cmd.id} 不存在", ActionErrorCode.NOT_FOUND)
            if (cmd.planId != null && (existing["plan_id"]?.jsonPrimitive?.contentOrNull).let { it != cmd.planId }) {
                throw ActionException("说明不可改挂其他计划（改挂=删旧建新）", ActionErrorCode.INVALID_REQUEST)
            }
            if (!repo.patchPlanNote(cmd.id, buildJsonObject { put("content", cmd.content) }, cmd.expectedVersion)) {
                throw ActionException(
                    "版本冲突：plan_note ${cmd.id} 已被他人修改",
                    ActionErrorCode.VERSION_CONFLICT,
                )
            }
            val snapshot = repo.planNoteById(cmd.id)!!
            CommandResult(op = cmd.op, targetId = cmd.id,
                snapshot = snapshot, note = "说明已更新——引用它的块一并生效")
        }
    }

    suspend fun deletePlanNote(cmd: ScheduleCommand.DeletePlanNote): CommandResult {
        val existing = repo.planNoteById(cmd.id)
            ?: throw ActionException("plan_note ${cmd.id} 不存在", ActionErrorCode.NOT_FOUND)
        repo.deletePlanNote(cmd.id)
        return CommandResult(op = cmd.op, targetId = cmd.id,
            snapshot = existing, note = "说明已删除，引用块已解绑（回落无说明态）")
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

    // ---- reflow_squeeze（水流模型物理挤压重算，audit-hardening #2——place/shift 命令层挂接）----

    /**
     * 物理挤压判定+重算（§7 水流模型，2026-12-29 用户拍板三口径）：
     * A 总量——AI 可动块总时长 > 当日预算（填充率红线 [FILL_RATE_PERCENT]%）；
     * B 重叠——focus 块（新放置/顺延块）与 AI 可动块窗口相交。
     * 任一命中→三级阻尼贪心（牺牲顺序=开始时间靠后者最先；spark 优先于 melted；庆祝豁免）
     * →单事务落库（原子纪律同 reflowDay B1）→data.undo 预像（§7「可一键撤销」）。
     * 未命中返回 null（调用方保持原命令返回不变——留白区插入无感不打扰）。
     */
    suspend fun reflowSqueeze(date: String, focusStartMin: Int, focusEndMin: Int): CommandResult? {
        val raw = repo.settingsAll().toStringMap()
        if (!SettingsKeys.initialized(raw)) return null // 作息未初始化：无预算基准，挤压判定不成立
        val wake = SettingsKeys.intOf(raw, SettingsKeys.WAKE_TIME)!!
        val sleep = SettingsKeys.intOf(raw, SettingsKeys.SLEEP_TIME)!!
        val sleepAdj = if (sleep <= wake) sleep + 1440 else sleep
        // 例外日（漫游）：fixed 全空——与 reflowDay 同口径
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
        val budget = available * FILL_RATE_PERCENT / 100

        val movable = blocks.filter {
            it.source == ScheduleBlock.SOURCE_AI && !it.pinned && !it.isCelebration &&
                (it.status == ScheduleBlock.STATUS_PROPOSED || it.status == ScheduleBlock.STATUS_CONFIRMED)
        }
        // A+B 双判（focus=新放置/顺延块窗口；跨午夜段按 [start, 1440]∪[0, end-1440] 相交）
        val fs = if (focusEndMin > 1440) focusStartMin else focusEndMin
        val overlap = movable.any { b ->
            val s = b.startMin.toInt()
            val e = if (b.endMin > 1440) 1440 else b.endMin.toInt()
            (focusStartMin < e && s < fs) || (focusEndMin > 1440 && b.endMin > 1440 && focusEndMin - 1440 > 0 && s < focusEndMin - 1440 && 0 < fs)
        }
        val total = movable.sumOf { ScheduleDay.spanMinutes(it.startMin.toInt(), it.endMin.toInt()) }
        if (!overlap && total <= budget) return null

        // 三级阻尼贪心（镜像 reflowDay：牺牲顺序=开始时间靠后者最先）
        val plans = HashMap<String, JsonObject?>()
        val sorted = movable.sortedByDescending { it.startMin }
        for (b in sorted) {
            b.planId?.takeIf { it !in plans }?.let { plans[it] = repo.planById(it) }
        }
        val undo = mutableListOf<JsonObject>()
        var sparked = 0
        var meltedCount = 0
        val sparkedIds = mutableListOf<String>()
        val meltedIds = mutableListOf<String>()
        val actions = mutableListOf<Pair<String, JsonObject>>()
        val movableArr = sorted.toMutableList()
        fun totalOf(list: List<ScheduleBlock>): Int =
            list.sumOf { ScheduleDay.spanMinutes(it.startMin.toInt(), it.endMin.toInt()) }
        for (i in movableArr.indices) {
            val alive = movableArr.filter { it.status != "melted" }
            if (totalOf(alive) <= budget) break
            val b = movableArr[i]
            val plan = b.planId?.let { plans[it] }
            val minViable = plan?.get("min_viable_action")?.let { (it as? JsonPrimitive)?.contentOrNull }
            val span = ScheduleDay.spanMinutes(b.startMin.toInt(), b.endMin.toInt())
            // undo 预像先记（重算前字段值 + 重算后 version 作 CAS 基准）
            val preVersion = b.version
            if (span > SPARK_MAX_MINUTES && !minViable.isNullOrEmpty()) {
                actions.add(b.id!! to buildJsonObject {
                    put("end_min", normEnd(b.startMin.toInt() + SPARK_MAX_MINUTES))
                    put("execution_quality", ScheduleBlock.QUALITY_SPARK)
                })
                undo.add(buildJsonObject {
                    put("id", JsonPrimitive(b.id!!))
                    put("status", JsonPrimitive(b.status))
                    put("end_min", JsonPrimitive(b.endMin))
                    put("execution_quality", JsonPrimitive(b.executionQuality))
                    put("cas_version", JsonPrimitive(preVersion + 1))
                })
                sparked++
                sparkedIds.add(b.id!!)
                movableArr[i] = withSpan(b, SPARK_MAX_MINUTES, melted = false)
            } else {
                actions.add(b.id!! to buildJsonObject { put("status", "melted") })
                undo.add(buildJsonObject {
                    put("id", JsonPrimitive(b.id!!))
                    put("status", JsonPrimitive(b.status))
                    put("end_min", JsonPrimitive(b.endMin))
                    put("execution_quality", JsonPrimitive(b.executionQuality))
                    put("cas_version", JsonPrimitive(preVersion + 1))
                })
                meltedCount++
                meltedIds.add(b.id!!)
                movableArr[i] = withSpan(b, 0, melted = true)
            }
        }
        if (actions.isEmpty()) return null // 理论上不可达（A 命中必有动作）——防御：零动作不打扰
        // 单事务落库（原子纪律同 reflowDay B1）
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
            op = "reflow_squeeze",
            data = buildJsonObject {
                put("date", JsonPrimitive(date))
                put("budget_minutes", JsonPrimitive(budget))
                put("sparked", JsonArray(sparkedIds.map { JsonPrimitive(it) }))
                put("melted", JsonArray(meltedIds.map { JsonPrimitive(it) }))
                put("undo", JsonArray(undo))
            },
            note = buildString {
                append("检测到日程被挤压：")
                if (sparked > 0) append("$sparked 项缩为 5 分钟启动版")
                if (sparked > 0 && meltedCount > 0) append("、")
                if (meltedCount > 0) append("$meltedCount 项已暂缓放回清单")
                append("（可撤销）")
            },
        )
    }

    // ---- restore_reflow（挤压重算整体还原，human-only——#2 撤销通道）----

    /**
     * 整体还原（§7「可一键撤销」）：逐块 CAS（cas_version=重算后版本）还原
     * status/end_min/execution_quality；任一版本漂移整单拒 VERSION_CONFLICT
     * （原子纪律同 panic_clear——撤销是审计动作，不允许半还原）。
     */
    suspend fun restoreReflow(cmd: ScheduleCommand.RestoreReflow): CommandResult {
        if (cmd.blocks.isEmpty()) {
            throw ActionException("restore_reflow 需要非空 blocks", ActionErrorCode.INVALID_REQUEST)
        }
        val nowMs = System.currentTimeMillis()
        repo.transaction { txn ->
            for (spec in cmd.blocks) {
                val rows = txn.rawUpdate(
                    "UPDATE schedule_blocks SET status = ?, end_min = ?, execution_quality = ?, " +
                        "version = version + 1, updated_at = ? WHERE id = ? AND version = ?",
                    listOf<Any?>(spec.status, spec.endMin, spec.executionQuality, nowMs, spec.id, spec.casVersion),
                )
                // 事务内禁 repo 重入读（DbWriteQueue 单线程再入即死锁——blockConflict 的
                // blockById 在事务持锁时挂起）：抛纯 ActionException，事务照常整体回滚。
                // restore_reflow human-only，latest 快照提示降为静态文案（AI 重试语义不适用）。
                if (rows == 0) throw ActionException(
                    "版本冲突：${cmd.op} 块 ${spec.id} 已被其他端修改（撤销预像失效）",
                    ActionErrorCode.VERSION_CONFLICT,
                    hint = "块已被并发修改——刷新日程后重新操作（撤销预像不可跨修改复用）",
                )
            }
        }
        return CommandResult(
            op = cmd.op,
            note = "已撤销重算：${cmd.blocks.size} 项恢复原状",
            data = buildJsonObject { put("restored", JsonArray(cmd.blocks.map { JsonPrimitive(it.id) })) },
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

    /** 挤压重算预算（audit-hardening #2 拍板：填充率红线 60%，与 propose_schedule 同一不变量）。 */
    private val FILL_RATE_PERCENT = 60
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

    /**
     * 版本冲突异常工厂（纯函数——事务内安全，2026-12-29 收口）。
     * 历史坑：原实现事务内调 repo.blockById 取 latest 快照，与 DbWriteQueue 单线程
     * 事务持锁再入即死锁（restoreReflow 漂移用例 60s 超时实证）。panic_clear 两处
     * 调用点因此保留原样（纯函数无重入）；panic_clear/restoreReflow 均 human-only，
     * latest 快照无 AI 消费面——降为纯异常，hint 保留重试指引。
     */
    private fun blockConflict(op: String, id: String): ActionException = ActionException(
        "版本冲突：$op 已被其他端修改",
        ActionErrorCode.VERSION_CONFLICT,
        hint = "直接在 latest 快照上合并重试",
    )

    private fun JsonObject.toStringMap(): Map<String, String> =
        entries.associate { (k, v) -> k to (v as? JsonPrimitive)?.contentOrNull.orEmpty() }
}
