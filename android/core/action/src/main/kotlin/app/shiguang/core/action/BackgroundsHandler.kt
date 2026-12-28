package app.shiguang.core.action

import app.shiguang.core.model.Background
import app.shiguang.core.model.ScheduleDay
import app.shiguang.core.model.ScheduleRules
import app.shiguang.core.model.rowToJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 背景域命令处理器（audit-hardening B5 自 ResidualHandler 按域拆分——机械搬运零逻辑
 * 改动）：upsert_background（手编契约四不可变；预算双指标仅拦 ai）+ merge_backgrounds
 * （原子批处理：模拟终态→终态校验→落库，背景草案 §2）+ 背景族共享辅助。
 * 契约 = docs/design/background-context-draft.md。
 */
internal class BackgroundsHandler(private val repo: BridgeRepositoryPort) {

    // ---- upsert_background（手编契约四不可变；预算双指标仅拦 ai）--------------------

    suspend fun upsertBackground(cmd: ScheduleCommand.UpsertBackground, actor: CommandActor): CommandResult {
        if (cmd.scope == Background.SCOPE_PLAN) {
            if (cmd.planId == null) {
                throw ActionException(
                    "scope=plan 需要 plan_id（行程背景挂在计划上）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            requirePlan(cmd.planId)
        } else if (cmd.planId != null) {
            throw ActionException(
                "scope=global 不应携带 plan_id（常驻画像不挂计划）",
                ActionErrorCode.INVALID_REQUEST,
            )
        }
        validateApplicableDates(cmd.op, cmd.applicableDates)

        val existing = cmd.id?.let { repo.backgroundById(it) }
        if (existing == null) {
            val b = Background(
                id = cmd.id,
                scope = cmd.scope,
                planId = cmd.planId,
                content = cmd.content,
                rawSourceText = cmd.rawSourceText,
                tags = cmd.tags ?: emptyList(),
                applicableDates = cmd.applicableDates,
                source = backgroundSource(actor),
                capturedBy = Background.CAPTURED_BY_ME,
                createdAt = null,
                updatedAt = null,
                version = 0,
            )
            if (cmd.scope == Background.SCOPE_GLOBAL && actor == CommandActor.AI) {
                requireGlobalBudget(cmd.op, additions = listOf(b))
            }
            val created = repo.addBackground(b.toMap())
            var note = backgroundNote(
                "已记录背景",
                mcpStringList(created["applicable_dates"]),
            )
            if (cmd.scope == Background.SCOPE_GLOBAL && actor == CommandActor.HUMAN) {
                note = appendBudgetWarning(note)
            }
            return CommandResult(
                op = cmd.op,
                targetId = created["id"]?.jsonPrimitive?.contentOrNull,
                snapshot = created,
                note = note,
            )
        }

        // 编辑路径：手编契约——scope/plan_id 出生定死，raw 永不变（忽略传入新原话）
        val existingScope = existing["scope"]?.jsonPrimitive?.contentOrNull
        val existingPlanId = existing["plan_id"]?.jsonPrimitive?.contentOrNull
        if (existingScope != cmd.scope || existingPlanId != cmd.planId) {
            throw ActionException(
                "背景 ${cmd.id} 已存在，scope/plan_id 不可变（现 scope=$existingScope）",
                ActionErrorCode.INVALID_REQUEST,
                hint = "改挂=删旧增新，走 merge_backgrounds 批命令",
            )
        }
        if (cmd.scope == Background.SCOPE_GLOBAL && actor == CommandActor.AI) {
            requireGlobalBudget(cmd.op, replace = Pair(cmd.id!!, cmd.content))
        }
        val patch = buildJsonObject {
            put("content", cmd.content)
            if (cmd.tags != null) put("tags", encStrList(cmd.tags))
            if (cmd.applicableDates != null) {
                put(
                    "applicable_dates",
                    cmd.applicableDates?.let { encStrList(it) } ?: JsonNull,
                )
            }
        }
        val ok = repo.patchBackground(cmd.id!!, patch, cmd.expectedVersion)
        if (!ok) throw backgroundConflict(cmd.op, cmd.id!!)
        val fresh = repo.backgroundById(cmd.id!!)!!
        var note = "已更新背景"
        val rawIn = cmd.rawSourceText
        val existingRaw = existing["raw_source_text"]?.jsonPrimitive?.contentOrNull
        if (rawIn != null && rawIn.trim().isNotEmpty() && rawIn != existingRaw) {
            note += "；raw_source_text 永不变，传入的新原话已忽略"
        }
        note = backgroundNote(note, mcpStringList(fresh["applicable_dates"]))
        if (existingScope == Background.SCOPE_GLOBAL && actor == CommandActor.HUMAN) {
            note = appendBudgetWarning(note)
        }
        return CommandResult(
            op = cmd.op,
            targetId = fresh["id"]?.jsonPrimitive?.contentOrNull,
            snapshot = fresh,
            note = note,
        )
    }

    // ---- merge_backgrounds（原子批处理：模拟终态→终态校验→落库，背景草案 §2）---------

    suspend fun mergeBackgrounds(cmd: ScheduleCommand.MergeBackgrounds, actor: CommandActor): CommandResult {
        for (o in cmd.ops) {
            if (o.kind != "upsert") continue
            if (o.content?.trim().isNullOrEmpty()) {
                throw ActionException(
                    "merge_backgrounds upsert 需要非空 content（归并后的归纳描述）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            if (o.id == null && o.scope == null) {
                throw ActionException(
                    "merge_backgrounds 建档项（无 id）需要 scope",
                    ActionErrorCode.INVALID_REQUEST,
                    hint = "global=常驻画像 / plan=行程背景（须带 plan_id）",
                )
            }
            validateApplicableDates(cmd.op, o.applicableDates)
        }

        val now = System.currentTimeMillis()
        val source = backgroundSource(actor)
        val createdIds = mutableListOf<String>()
        val updatedIds = mutableListOf<String>()
        var deletedCount = 0

        repo.transaction { txn ->
            val all = LinkedHashMap<String, Background>()
            for (r in txn.query("backgrounds")) {
                val b = Background.fromMap(rowToJson(r))
                all[b.id!!] = b
            }
            val currentGlobals = all.values.filter { it.scope == Background.SCOPE_GLOBAL }

            // 同一事务快照上模拟终态（不落库）
            val sim = LinkedHashMap(all)
            val toDelete = mutableListOf<String>()
            val toInsert = mutableListOf<Background>()
            val toUpdate = mutableListOf<Background>()
            for (o in cmd.ops) {
                when (o.kind) {
                    "delete" -> {
                        val hit = sim.remove(o.id)
                        if (hit == null) {
                            throw ActionException(
                                "背景不存在：${o.id}（整批拒绝，未落库）",
                                ActionErrorCode.NOT_FOUND,
                                hint = "以拒绝体 data 携带的当前现场为准重发 ops",
                            )
                        }
                        toDelete.add(o.id!!)
                    }
                    "upsert" -> {
                        val existing = o.id?.let { sim[it] }
                        if (existing != null) {
                            if ((o.scope != null && o.scope != existing.scope) ||
                                (o.planId != null && o.planId != existing.planId)
                            ) {
                                throw ActionException(
                                    "背景 ${existing.id} 的 scope/plan_id 不可变（编辑载荷与现值不符）",
                                    ActionErrorCode.INVALID_REQUEST,
                                    hint = "改挂=删旧增新（拆成 delete + 建档 upsert）",
                                )
                            }
                            val updated = existing.copy(
                                content = o.content!!,
                                tags = o.tags ?: existing.tags,
                                applicableDates = o.applicableDates ?: existing.applicableDates,
                            )
                            sim[updated.id!!] = updated
                            toUpdate.add(updated)
                        } else {
                            val scope = o.scope ?: throw ActionException(
                                "背景 ${o.id} 不存在，按建档处理需要 scope",
                                ActionErrorCode.INVALID_REQUEST,
                                hint = "global=常驻画像 / plan=行程背景（须带 plan_id）",
                            )
                            if (scope != Background.SCOPE_GLOBAL && scope != Background.SCOPE_PLAN) {
                                throw ActionException(
                                    "scope 非法：$scope（global/plan）",
                                    ActionErrorCode.INVALID_REQUEST,
                                )
                            }
                            if (scope == Background.SCOPE_PLAN) {
                                if (o.planId == null) {
                                    throw ActionException(
                                        "scope=plan 需要 plan_id", ActionErrorCode.INVALID_REQUEST,
                                    )
                                }
                                val planHit = txn.query(
                                    "plans", columns = listOf("id"),
                                    where = "id = ?", args = listOf(o.planId), limit = 1,
                                )
                                if (planHit.isEmpty()) {
                                    throw ActionException(
                                        "计划不存在：${o.planId}",
                                        ActionErrorCode.NOT_FOUND,
                                        hint = "先 list_plans 确认 id",
                                    )
                                }
                            }
                            val id = o.id ?: repo.newId()
                            val b = Background(
                                id = id,
                                scope = scope,
                                planId = o.planId,
                                content = o.content!!,
                                rawSourceText = o.rawSourceText,
                                tags = o.tags ?: emptyList(),
                                applicableDates = o.applicableDates,
                                source = source,
                                capturedBy = Background.CAPTURED_BY_ME,
                                createdAt = now,
                                updatedAt = now,
                                version = 0,
                            )
                            sim[id] = b
                            toInsert.add(b)
                            createdIds.add(id)
                        }
                    }
                    else -> throw ActionException(
                        "未知 op kind：${o.kind}（delete/upsert）",
                        ActionErrorCode.INVALID_REQUEST,
                    )
                }
            }

            // 终态校验（§2 统一式）：仅拦 ai actor；不过=异常令事务整体回滚
            val finalGlobals = sim.values.filter { it.scope == Background.SCOPE_GLOBAL }
            val count = finalGlobals.size
            val chars = finalGlobals.sumOf { it.content.length }
            if (actor == CommandActor.AI &&
                (count > ScheduleRules.GLOBAL_BACKGROUNDS_MAX ||
                    chars > ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX)
            ) {
                throw ActionException(
                    "归并后终态仍超预算：$count 条（上限 ${ScheduleRules.GLOBAL_BACKGROUNDS_MAX}）、" +
                        "$chars 字（上限 ${ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX}）",
                    ActionErrorCode.BUDGET_EXCEEDED,
                    hint = "把更多旧条目并进来或再删几条冗余项，使终态回到预算内后重试",
                    data = buildJsonObject {
                        put("limit", buildJsonObject {
                            put("entries", ScheduleRules.GLOBAL_BACKGROUNDS_MAX)
                            put("chars", ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX)
                        })
                        put("final_state", buildJsonObject {
                            put("entries", count)
                            put("chars", chars)
                        })
                        put("current", JsonArray(currentGlobals.map { it.toMcpJson() }))
                    },
                )
            }

            // 落库（同事务）：先删后增，避免同 id 先插后删的死键序
            for (id in toDelete) txn.delete("backgrounds", where = "id = ?", args = listOf(id))
            deletedCount = toDelete.size
            for (b in toUpdate) {
                txn.update(
                    "backgrounds",
                    buildJsonObject {
                        put("content", b.content)
                        put("tags", encStrList(b.tags))
                        put(
                            "applicable_dates",
                            b.applicableDates?.let { encStrList(it) } ?: JsonNull,
                        )
                        put("updated_at", now)
                        put("version", b.version + 1)
                    },
                    where = "id = ?", args = listOf(b.id!!),
                )
                updatedIds.add(b.id!!)
            }
            for (b in toInsert) txn.insert("backgrounds", b.toMap())
        }

        var note = "已原子归并：删 $deletedCount / 改 ${updatedIds.size} / 增 ${createdIds.size}"
        if (actor == CommandActor.HUMAN) note = appendBudgetWarning(note)
        return CommandResult(
            op = cmd.op,
            note = note,
            data = buildJsonObject {
                put("deleted_count", deletedCount)
                put("updated", JsonArray(updatedIds.map { JsonPrimitive(it) }))
                put("created", JsonArray(createdIds.map { JsonPrimitive(it) }))
            },
        )
    }

    // ---- 背景族共享辅助（Dart _requireGlobalBudget/_validateApplicableDates 等价）----

    private fun backgroundSource(actor: CommandActor): String =
        if (actor == CommandActor.AI) Background.SOURCE_AI_DERIVED else Background.SOURCE_USER

    /** applicable_dates 逐元素双检（写入口校验单点）：畸形=拒绝而非静默丢。 */
    private fun validateApplicableDates(op: String, dates: List<String>?) {
        if (dates == null) return
        for (d in dates) {
            if (ScheduleDay.tryParseIsoDate(d) == null) {
                throw ActionException(
                    "$op applicable_dates 含非法日期「$d」",
                    ActionErrorCode.INVALID_REQUEST,
                    hint = "单日 ISO 日期字符串数组（如 [\"2026-10-08\",\"2026-10-09\"]），一律日历日；" +
                        "瞬态窗本就该短，超过 ${ScheduleRules.BACKGROUND_DATE_WINDOW_ADVISE_DAYS} 天请改为长期背景（不带日期窗）",
                )
            }
        }
    }

    /** 长窗劝改（§2）：日期窗超过阈值提示改长期——劝改非拦截。 */
    private fun backgroundNote(prefix: String, dates: List<String>?): String {
        if (dates != null && dates.size > ScheduleRules.BACKGROUND_DATE_WINDOW_ADVISE_DAYS) {
            return "$prefix；日期窗 ${dates.size} 天偏长，建议改为长期背景（去掉日期窗）"
        }
        return prefix
    }

    /** scope=global 注入预算终态校验：落库前评估最终状态（additions=新建、replace=编辑改写）。 */
    private suspend fun requireGlobalBudget(
        op: String,
        additions: List<Background> = emptyList(),
        replace: Pair<String, String>? = null,
    ) {
        val globals = globalBackgroundRows()
        var count = globals.size
        var chars = globals.sumOf { (it["content"] as? JsonPrimitive)?.contentOrNull?.length ?: 0 }
        if (replace != null) {
            val (id, content) = replace
            for (b in globals) {
                if (b["id"]?.jsonPrimitive?.contentOrNull == id) {
                    chars += content.length -
                        ((b["content"] as? JsonPrimitive)?.contentOrNull?.length ?: 0)
                    break
                }
            }
        }
        count += additions.size
        chars += additions.sumOf { it.content.length }
        if (count <= ScheduleRules.GLOBAL_BACKGROUNDS_MAX &&
            chars <= ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX
        ) {
            return
        }
        throw ActionException(
            "全局背景注入预算超限：终态 $count 条（上限 ${ScheduleRules.GLOBAL_BACKGROUNDS_MAX}）、" +
                "$chars 字（上限 ${ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX}）",
            ActionErrorCode.BUDGET_EXCEEDED,
            hint = "发起归并询问后重试：给出具体归并方案（哪几条并成哪条），经用户确认后用 " +
                "merge_backgrounds 执行；或建议用户在 app 内手动处理（human 通道不受预算拦截）",
            data = buildJsonObject {
                put("limit", buildJsonObject {
                    put("entries", ScheduleRules.GLOBAL_BACKGROUNDS_MAX)
                    put("chars", ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX)
                })
                put("final_state", buildJsonObject {
                    put("entries", count)
                    put("chars", chars)
                })
                put("current", JsonArray(globals))
            },
        )
    }

    /** human 通道温和提示（§2：人可以任性，AI 必须讲理——写后超刻度不拦、只提示）。 */
    private suspend fun appendBudgetWarning(note: String): String {
        val globals = globalBackgroundRows()
        val chars = globals.sumOf { (it["content"] as? JsonPrimitive)?.contentOrNull?.length ?: 0 }
        if (globals.size <= ScheduleRules.GLOBAL_BACKGROUNDS_MAX &&
            chars <= ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX
        ) {
            return note
        }
        return "$note；全局背景 ${globals.size} 条/$chars 字已超预算刻度" +
            "（${ScheduleRules.GLOBAL_BACKGROUNDS_MAX} 条/${ScheduleRules.GLOBAL_BACKGROUNDS_CHARS_MAX} 字），" +
            "建议在方便时归并"
    }

    private suspend fun backgroundConflict(op: String, id: String): ActionException {
        val b = repo.backgroundById(id)
        return ActionException(
            "版本冲突：$op 已被其他端修改（expected_version 不匹配）",
            ActionErrorCode.VERSION_CONFLICT,
            hint = "直接在返回的 latest 快照上合并你的修改重试，不要重拉",
            data = b?.let {
                buildJsonObject {
                    put("code", "version_conflict")
                    put("latest", it)
                }
            },
        )
    }

    private suspend fun globalBackgroundRows(): List<JsonObject> =
        ((repo.listBackgrounds() as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList())
            .filter { (it["scope"] as? JsonPrimitive)?.contentOrNull == Background.SCOPE_GLOBAL }

    /** MCP JSON 的字符串数组取值（tags/applicable_dates——toMcpJson 数组形）。 */
    private fun mcpStringList(v: kotlinx.serialization.json.JsonElement?): List<String>? {
        if (v == null || v is JsonNull) return null
        return (v as? JsonArray)?.mapNotNull { e -> (e as? JsonPrimitive)?.takeIf { it.isString }?.content }
    }

    /** JSON 串化单点（Dart jsonEncode(List<String>) 同构——DB TEXT 列与 patch 载荷共用）。 */
    private fun encStrList(list: List<String>): JsonPrimitive =
        JsonPrimitive(JsonArray(list.map { JsonPrimitive(it) }).toString())

    private suspend fun requirePlan(id: String): JsonObject =
        repo.planById(id) ?: throw ActionException("计划不存在：id=$id", ActionErrorCode.NOT_FOUND)
}
