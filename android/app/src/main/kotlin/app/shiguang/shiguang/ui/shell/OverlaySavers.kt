package app.shiguang.shiguang.ui.shell

import androidx.compose.runtime.saveable.Saver
import app.shiguang.core.model.Artifact
import app.shiguang.core.model.Plan
import app.shiguang.core.model.ScheduleBlock
import app.shiguang.shiguang.ui.schedule.QuickNoteDraft
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate

/**
 * 壳层浮层态 Bundle 保存器族（audit-hardening B7：丢失点 #9 契约——壳层浮层态
 * rememberSaveable，进程死亡/配置变更后浮层可恢复）。模型无 @Serializable，统一走
 * 「map JSON 字符串」往返（toMcpJson/toMap ↔ fromMap）；坏串/空串返回 null=浮层不恢复。
 */

private fun JsonObject.stringified(): String = toString()

private fun String.parsed(): JsonObject? =
    runCatching { Json.parseToJsonElement(this).jsonObject }.getOrNull()

/** 块弹层宿主态（ScheduleBlock 经 mcp JSON 往返）。 */
fun scheduleBlockSaver(): Saver<ScheduleBlock?, String> = Saver(
    save = { it?.toMcpJson()?.stringified().orEmpty() },
    restore = { if (it.isEmpty()) null else it.parsed()?.let { o -> ScheduleBlock.fromMap(o) } },
)

/** 凭证 shellVoucher（Artifact 经 map JSON 往返）。 */
fun artifactSaver(): Saver<Artifact?, String> = Saver(
    save = { it?.toMap()?.stringified().orEmpty() },
    restore = { if (it.isEmpty()) null else it.parsed()?.let { o -> Artifact.fromMap(o) } },
)

private const val QND_DELIM = "\u0001"

/** 快记草稿（三标量字段单串往返；null 草稿存空串）。 */
val quickNoteDraftSaver: Saver<QuickNoteDraft?, String> = Saver(
    save = {
        if (it == null) "" else listOf(
            it.text,
            it.important.toString(),
            it.deadline?.toString().orEmpty(),
        ).joinToString(QND_DELIM)
    },
    restore = {
        if (it.isEmpty()) null else {
            val parts = it.split(QND_DELIM)
            if (parts.size < 3) null else QuickNoteDraft(
                text = parts[0],
                important = parts[1] == "true",
                deadline = parts[2].takeIf { s -> s.isNotEmpty() }?.let { d -> LocalDate.parse(d) },
            )
        }
    },
)

private const val SWAP_BLOCK_KEY = "block"

private const val SWAP_PLANS_KEY = "plans"

/** 换乘候选宿主态（块 + 候选池列表同帧往返）。 */
fun swapRequestSaver(): Saver<Pair<ScheduleBlock, List<Plan>>?, String> = Saver(
    save = { value ->
        val (block, plans) = value ?: return@Saver ""
        buildJsonObject {
            put(SWAP_BLOCK_KEY, block.toMcpJson())
            put(SWAP_PLANS_KEY, JsonArray(plans.map { it.toMap() }))
        }.stringified()
    },
    restore = {
        if (it.isEmpty()) null else it.parsed()?.let { o ->
            val block = (o[SWAP_BLOCK_KEY] as? JsonObject)?.let { b -> ScheduleBlock.fromMap(b) }
                ?: return@let null
            val plans = (o[SWAP_PLANS_KEY] as? JsonArray)
                ?.mapNotNull { e -> (e as? JsonObject)?.let { Plan.fromMap(it) } } ?: emptyList()
            block to plans
        }
    },
)
