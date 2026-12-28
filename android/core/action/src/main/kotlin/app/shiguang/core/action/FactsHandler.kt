package app.shiguang.core.action

import app.shiguang.core.model.Artifact
import app.shiguang.core.model.ArtifactRules
import app.shiguang.core.model.PlanIdArg
import app.shiguang.core.model.ScheduleDay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 凭证域命令处理器（audit-hardening B5 自 ResidualHandler 按域拆分——机械搬运零逻辑
 * 改动）：upsert_facts（raw 占位出生 + 编辑追加只增 + 出生确认）+ 凭证写语义件
 * （枚举严进/截断优于拒绝/rule 生效窗）。契约 = docs/design/fact-user-relay-draft.md。
 */
internal class FactsHandler(private val repo: BridgeRepositoryPort) {

    private suspend fun requirePlan(id: String): JsonObject =
        repo.planById(id) ?: throw ActionException("计划不存在：id=$id", ActionErrorCode.NOT_FOUND)

    private suspend fun requireBlock(id: String): JsonObject =
        repo.blockById(id) ?: throw ActionException("块不存在：id=$id", ActionErrorCode.NOT_FOUND)

    // ---- upsert_facts（raw 占位出生 + 编辑追加只增 + 出生确认）-----------------------

    suspend fun upsertFacts(cmd: ScheduleCommand.UpsertFacts, actor: CommandActor): CommandResult {
        validateFactsEnums(cmd)
        if (cmd.planId != null) requirePlan(cmd.planId)
        val notes = mutableListOf<String>()
        val badge = clipBadge(cmd.badge, notes)
        val heroMetrics = clipHeroMetrics(cmd.heroMetrics, notes)

        // ---- 建档（分享原文入册 raw 一字不解析 / AI 对话投喂直接结构化）----
        if (cmd.id == null) {
            if (cmd.title == null) {
                throw ActionException("upsert_facts 建档需要 title", ActionErrorCode.INVALID_REQUEST)
            }
            if (cmd.origin == null) {
                throw ActionException(
                    "upsert_facts 建档需要 origin（shared/quicknote/ai/manual）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            if (cmd.category == null || cmd.sourceKind == null) {
                throw ActionException(
                    "upsert_facts 建档需要 category/source_kind（编辑路径缺省=不变）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            // 出生确认（§1.2）：raw 建档零解析定不了正确类别——猜即第二真相，
            // 命令层强制 verbal/verbal 占位；终值由首次 structured 回填定。
            if ((cmd.state ?: Artifact.STATE_RAW) == Artifact.STATE_RAW &&
                (cmd.category != Artifact.CATEGORY_VERBAL || cmd.sourceKind != Artifact.SOURCE_VERBAL)
            ) {
                throw ActionException(
                    "raw 建档（state 缺省或=raw）只接受 category=verbal + source_kind=verbal；" +
                        "AI 对话投喂结构化凭证请显式传 state=\"structured\" 并给出正确的 category/source_kind",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            val payload = Artifact.payloadWithRefs(
                buildJsonObject {
                    heroMetrics?.let { put("hero_metrics", JsonArray(it)) }
                    cmd.timeAnchors?.let { put("time_anchors", JsonArray(it)) }
                    cmd.constraints?.let { put("constraints", it) }
                    cmd.ruleScope?.let { put("rule_scope", it) }
                    cmd.location?.let { put("location", it) }
                    cmd.copyableCode?.let { put("copyable_code", it) }
                    cmd.contactPhone?.let { put("contact_phone", it) }
                    cmd.rawText?.let { put("raw_text", it) }
                },
                if (cmd.planId != null) PlanIdArg.Set(cmd.planId) else PlanIdArg.Remove,
            )
            validateRuleScope(payload) // §9.2 Q-A：kind=rule 必须显式给出生效窗
            val art = Artifact(
                id = null,
                category = cmd.category,
                sourceKind = cmd.sourceKind,
                state = cmd.state ?: Artifact.STATE_RAW,
                origin = cmd.origin,
                title = cmd.title,
                badge = badge,
                payload = payload,
                attachments = emptyList(),
                capturedBy = Artifact.CAPTURED_BY_ME,
                planId = cmd.planId,
                createdAt = null,
                updatedAt = null,
                version = 0,
            )
            // 升格流（fact §9.5-6 v5 反转）：block_id 走块侧单点写——凭证插行与
            // 块回填同事务原子，凭证侧零绑定；块已日切删除=绑定静默跳过
            val created = repo.addArtifact(art.toMap(), cmd.blockId)
            val baseNote = if (created["state"]?.jsonPrimitive?.contentOrNull == Artifact.STATE_RAW) {
                "已记下原文（待 AI 提炼）"
            } else {
                "已记录凭证"
            }
            return CommandResult(
                op = cmd.op,
                targetId = created["id"]?.jsonPrimitive?.contentOrNull,
                snapshot = created,
                note = (listOf(baseNote) + notes).joinToString("；"),
            )
        }

        // ---- 编辑（提炼回填 / 改挂 / 作废）：字段级 merge，只覆盖传入槽位 ----
        val existing = repo.artifactById(cmd.id)
            ?: throw ActionException("凭证不存在: ${cmd.id}", ActionErrorCode.NOT_FOUND)
        val existingVersion = existing["version"]?.jsonPrimitive?.longOrNull ?: 0L
        if (cmd.expectedVersion != null && cmd.expectedVersion != existingVersion) {
            throw ActionException(
                "版本冲突：凭证已被他人更新",
                ActionErrorCode.VERSION_CONFLICT,
                data = buildJsonObject {
                    put("code", "version_conflict")
                    put("latest", existing)
                },
            )
        }
        val existingPayload = (existing["payload"] as? JsonObject) ?: JsonObject(emptyMap())
        val existingPlanId = (existing["plan_id"] as? JsonPrimitive)?.contentOrNull

        // raw_text 追加双段只增不清（改签 SOP：改签前后两段短信都要留）
        var rawText = (existingPayload["raw_text"] as? JsonPrimitive)?.contentOrNull
        if (cmd.rawText != null && cmd.rawText != rawText) {
            val appended = rawText != null && rawText.isNotEmpty()
            rawText = if (appended) "$rawText\n${cmd.rawText}" else cmd.rawText
            if (appended) notes.add("原文已追加存档")
        }

        val mergedPayload = Artifact.payloadWithRefs(
            buildJsonObject {
                for ((k, v) in existingPayload) put(k, v)
                heroMetrics?.let { put("hero_metrics", JsonArray(it)) }
                cmd.timeAnchors?.let { put("time_anchors", JsonArray(it)) }
                cmd.constraints?.let { put("constraints", it) }
                cmd.ruleScope?.let { put("rule_scope", it) }
                cmd.location?.let { put("location", it) }
                cmd.copyableCode?.let { put("copyable_code", it) }
                cmd.contactPhone?.let { put("contact_phone", it) }
                rawText?.let { put("raw_text", it) }
            },
            run {
                val mergedPlanId = cmd.planId ?: existingPlanId
                if (mergedPlanId != null) PlanIdArg.Set(mergedPlanId) else PlanIdArg.Remove
            },
        )
        validateRuleScope(mergedPayload) // §9.2 Q-A：kind=rule 必须显式给出生效窗
        // 出生确认（§1.2 唯一例外）：raw 占位行首次转 structured 时允许定
        // category/source_kind 终值（单事务同写列）；structured 后二值恒不可变。
        val birth = (existing["state"]?.jsonPrimitive?.contentOrNull == Artifact.STATE_RAW) &&
            (cmd.state == Artifact.STATE_STRUCTURED)
        // 出生确认严进（§9.5-7）：raw→structured 必须显式给出 category/source_kind——
        // 缺失即拒，严禁静默沿用 verbal/verbal 占位。防漏填不防填错。
        if (birth && (cmd.category == null || cmd.sourceKind == null)) {
            throw ActionException(
                "raw 提炼回填（state=structured）需要显式给出 category 与 source_kind（出生确认，§9.5-7）",
                ActionErrorCode.INVALID_REQUEST,
                hint = "category: transit/ticket/hotel/venue/verbal；" +
                    "source_kind: booking/announcement/verbal；拿不准请先按最贴切值填写并在回显中请用户确认——缺失不再静默沿用 verbal 占位",
            )
        }
        val now = System.currentTimeMillis()
        val bindBlock = cmd.blockId != null
        val demote = cmd.state == Artifact.STATE_VOIDED &&
            (existing["state"]?.jsonPrimitive?.contentOrNull != Artifact.STATE_VOIDED)
        repo.transaction { txn ->
            // CAS 影响行数核对（audit-hardening A5）：版本已被并发改写时静默 0 行
            // 曾伪装成「已更新」回旧版本号——0 行即冲突，异常触发整体回滚。
            val rows = txn.update(
                "artifacts",
                buildJsonObject {
                    cmd.title?.let { put("title", it) }
                    badge?.let { put("badge", it) }
                    cmd.state?.let { put("state", it) }
                    if (birth) put("category", cmd.category ?: (existing["category"]?.jsonPrimitive?.contentOrNull ?: Artifact.CATEGORY_VERBAL))
                    if (birth) put("source_kind", cmd.sourceKind ?: (existing["source_kind"]?.jsonPrimitive?.contentOrNull ?: Artifact.SOURCE_VERBAL))
                    put("payload", Artifact.encodePayload(mergedPayload))
                    cmd.planId?.let { put("plan_id", it) }
                    put("updated_at", now)
                    put("version", existingVersion + 1)
                },
                "id = ? AND version = ?",
                listOf(cmd.id, existingVersion),
            )
            if (rows == 0) {
                throw ActionException(
                    "版本冲突：凭证已被其他端更新（expected_version 不匹配）",
                    ActionErrorCode.VERSION_CONFLICT,
                    hint = "重试前重拉 latest 快照（外层预检已回带 latest，本层为事务内防御收口）",
                )
            }
            if (bindBlock) {
                // 编辑路径升格回填（fact §9.5-6）：block_id 入参走块侧单点写（同事务，幂等）
                txn.rawUpdate(
                    "UPDATE schedule_blocks SET artifact_id = ?, version = version + 1, updated_at = ? WHERE id = ?",
                    listOf(cmd.id, now, cmd.blockId),
                )
            }
            if (demote) {
                // 反转关联：作废后**所有引用块**置空挂载并降格 pinned（1:N 软引用，绝不删块）
                txn.rawUpdate(
                    "UPDATE schedule_blocks SET pinned = 0, artifact_id = NULL, version = version + 1, updated_at = ? WHERE artifact_id = ?",
                    listOf(now, cmd.id),
                )
            }
        }
        val fresh = repo.artifactById(cmd.id)!!
        val editNote = when {
            cmd.state == Artifact.STATE_VOIDED -> "已标记作废（存证保留，关联块已解除钉定）"
            cmd.planId != null && cmd.planId != existingPlanId -> "已改挂凭证"
            else -> "已更新凭证"
        }
        return CommandResult(
            op = cmd.op,
            targetId = fresh["id"]?.jsonPrimitive?.contentOrNull,
            snapshot = fresh,
            note = (listOf(editNote) + notes).joinToString("；"),
        )
    }

    // ---- 凭证写语义件（枚举严进/截断优于拒绝/rule 生效窗）--------------------------

    /** 枚举严进（写入口拒畸形；读侧容错防御是另一道，见 Artifact.decodePayload）。 */
    private fun validateFactsEnums(cmd: ScheduleCommand.UpsertFacts) {
        val categories = setOf(
            Artifact.CATEGORY_TRANSIT, Artifact.CATEGORY_TICKET, Artifact.CATEGORY_HOTEL,
            Artifact.CATEGORY_VENUE, Artifact.CATEGORY_VERBAL,
        )
        if (cmd.category != null && cmd.category !in categories) {
            throw ActionException(
                "upsert_facts category 非法：${cmd.category}",
                ActionErrorCode.INVALID_REQUEST,
                hint = "transit/ticket/hotel/venue/verbal",
            )
        }
        val sourceKinds = setOf(
            Artifact.SOURCE_BOOKING, Artifact.SOURCE_ANNOUNCEMENT, Artifact.SOURCE_VERBAL,
        )
        if (cmd.sourceKind != null && cmd.sourceKind !in sourceKinds) {
            throw ActionException(
                "upsert_facts source_kind 非法：${cmd.sourceKind}",
                ActionErrorCode.INVALID_REQUEST,
                hint = "booking/announcement/verbal",
            )
        }
        val states = setOf(Artifact.STATE_RAW, Artifact.STATE_STRUCTURED, Artifact.STATE_VOIDED)
        if (cmd.state != null && cmd.state !in states) {
            throw ActionException(
                "upsert_facts state 非法：${cmd.state}",
                ActionErrorCode.INVALID_REQUEST,
                hint = "raw/structured/voided",
            )
        }
        val origins = setOf(
            Artifact.ORIGIN_SHARED, Artifact.ORIGIN_QUICKNOTE, Artifact.ORIGIN_AI, Artifact.ORIGIN_MANUAL,
        )
        if (cmd.origin != null && cmd.origin !in origins) {
            throw ActionException(
                "upsert_facts origin 非法：${cmd.origin}",
                ActionErrorCode.INVALID_REQUEST,
                hint = "shared/quicknote/ai/manual",
            )
        }
        validateTimeAnchors(cmd.op, cmd.timeAnchors)
    }

    /** time_anchors 写入口严进：kind ∈ moment/span/rule；date/end_date 合法日历日（§1.3）。 */
    private fun validateTimeAnchors(op: String, anchors: List<JsonObject>?) {
        if (anchors == null) return
        anchors.forEachIndexed { i, a ->
            val kind = (a["kind"] as? JsonPrimitive)?.contentOrNull
            if (kind == null || kind !in setOf("moment", "span", "rule")) {
                throw ActionException(
                    "$op time_anchors[$i] kind 非法：$kind（moment/span/rule）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
            for (key in listOf("date", "end_date")) {
                val v = (a[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                if (v != null && ScheduleDay.tryParseIsoDate(v) == null) {
                    throw ActionException(
                        "$op time_anchors[$i].$key 非法日期：$v（须为 YYYY-MM-DD 合法日历日）",
                        ActionErrorCode.INVALID_REQUEST,
                    )
                }
            }
        }
    }

    /** 截断优于拒绝（§1.2）：badge 超 12 字符截断并记 note。 */
    private fun clipBadge(badge: String?, notes: MutableList<String>): String? {
        if (badge == null) return null
        if (badge.length <= ArtifactRules.BADGE_MAX_CHARS) return badge
        notes.add("badge 超 ${ArtifactRules.BADGE_MAX_CHARS} 字符已截断")
        return badge.substring(0, ArtifactRules.BADGE_MAX_CHARS)
    }

    /** hero_metrics 超 3 项截前 3 落库（截断优于拒绝，不阻断不抛错）。 */
    private fun clipHeroMetrics(raw: List<JsonObject>?, notes: MutableList<String>): List<JsonObject>? {
        if (raw == null) return null
        if (raw.size <= ArtifactRules.HERO_METRICS_MAX) return raw
        notes.add("hero_metrics 超 ${ArtifactRules.HERO_METRICS_MAX} 项已截前 ${ArtifactRules.HERO_METRICS_MAX}")
        return raw.subList(0, ArtifactRules.HERO_METRICS_MAX)
    }

    /** §9.2 Q-A：kind=rule 的凭证建档必须显式给出生效窗，漏填即拒（杜绝永久生效误杀红线）。 */
    private fun validateRuleScope(payload: JsonObject) {
        val anchors = payload["time_anchors"] as? JsonArray ?: return
        val hasRule = anchors.any { e ->
            (e as? JsonObject)?.get("kind")?.jsonPrimitive?.contentOrNull == "rule"
        }
        if (!hasRule) return
        if (!FactRules.ruleScopeComplete(payload["rule_scope"] as? JsonObject)) {
            throw ActionException(
                "kind=rule 的凭证建档必须显式给出 rule_scope.valid_from 与 valid_to（§9.2 Q-A）",
                ActionErrorCode.INVALID_REQUEST,
                hint = "单日规则两者相等；plans 无日期字段，缺省继承行程窗已作废，缺失即拒避免红线永久生效误杀",
            )
        }
    }
}
