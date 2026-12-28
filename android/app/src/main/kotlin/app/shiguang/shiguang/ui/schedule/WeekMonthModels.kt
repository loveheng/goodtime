package app.shiguang.shiguang.ui.schedule

import app.shiguang.core.model.FixedSlot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 周月视图类型化读模型（audit-hardening B6：ScheduleQueries 裸 JsonObject 在 VM 装载
 * 时一次性映射，UI 重组零重复解析）。字段语义 = weekOverview/monthOverview JSON 契约。
 */

/** 周视图紧凑块（effective_label=计划标题兜底块 label，ScheduleQueries 组装）。 */
data class WeekBlock(
    val id: String?,
    val startMin: Int,
    val endMin: Int,
    val status: String?,
    val isCelebration: Boolean,
    val isHuman: Boolean,
    val effectiveLabel: String?,
)

/** 周视图单日：7 列网格一列（fixed 纯色带 + 紧凑块）。 */
data class WeekDayData(
    val date: String,
    val weekday: String,
    val isException: Boolean,
    val blocks: List<WeekBlock>,
    val fixedOnDate: List<FixedSlot>,
    val fixedSpillover: List<FixedSlot>,
)

/** 周视图整周（week_start=周一 ISO；wake/sleepAdj=聚焦窗边界分钟）。 */
data class WeekOverviewData(
    val weekStart: String,
    val wake: Int,
    val sleepAdj: Int,
    val days: List<WeekDayData>,
)

/** 月历单格摘要：状态点阵计数 + 🔥/🎂 微标 + 例外日标签。 */
data class MonthDayData(
    val date: String,
    val done: Int,
    val missed: Int,
    val proposed: Int,
    val human: Int,
    val sparkDone: Boolean,
    val celebration: Boolean,
    val exception: String?,
)

/** 月历整月（today=今日 ISO，点阵与今日圈共源）。 */
data class MonthOverviewData(
    val year: Int,
    val month: Int,
    val today: String,
    val days: List<MonthDayData>,
)

private fun prims(raw: JsonObject): Map<String, JsonPrimitive> =
    raw.entries.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it } }.toMap()

/** ScheduleQueries.weekOverview JSON → 类型化模型（VM 装载期单次映射）。 */
internal fun parseWeekOverview(raw: JsonObject): WeekOverviewData {
    val days = (raw["days"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()
    return WeekOverviewData(
        weekStart = (raw["week_start"] as? JsonPrimitive)?.contentOrNull ?: "",
        wake = (raw["wake"] as? JsonPrimitive)?.intOrNull ?: 420,
        sleepAdj = (raw["sleep_adj"] as? JsonPrimitive)?.intOrNull ?: 1380,
        days = days.map { d ->
            val fixedOnDate = (d["fixed_on_date"] as? JsonArray)?.filterIsInstance<JsonObject>()
                ?.map { FixedSlot.fromMap(it) } ?: emptyList()
            val fixedSpillover = (d["fixed_spillover"] as? JsonArray)?.filterIsInstance<JsonObject>()
                ?.map { FixedSlot.fromMap(it) } ?: emptyList()
            val blocks = (d["blocks"] as? JsonArray)?.filterIsInstance<JsonObject>()
                ?.map { b ->
                    val p = prims(b)
                    WeekBlock(
                        id = p["id"]?.contentOrNull,
                        startMin = p["start_min"]?.intOrNull ?: 0,
                        endMin = p["end_min"]?.intOrNull ?: 0,
                        status = p["status"]?.contentOrNull,
                        isCelebration = p["is_celebration"]?.booleanOrNull == true,
                        isHuman = p["source"]?.contentOrNull == "human",
                        effectiveLabel = p["effective_label"]?.contentOrNull,
                    )
                } ?: emptyList()
            WeekDayData(
                date = (d["date"] as? JsonPrimitive)?.contentOrNull ?: "",
                weekday = (d["weekday"] as? JsonPrimitive)?.contentOrNull ?: "",
                isException = d["exception"] is JsonNull,
                blocks = blocks,
                fixedOnDate = fixedOnDate,
                fixedSpillover = fixedSpillover,
            )
        },
    )
}

/** ScheduleQueries.monthOverview JSON → 类型化模型（VM 装载期单次映射）。 */
internal fun parseMonthOverview(raw: JsonObject): MonthOverviewData {
    val days = (raw["days"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()
    return MonthOverviewData(
        year = (raw["year"] as? JsonPrimitive)?.intOrNull ?: 0,
        month = (raw["month"] as? JsonPrimitive)?.intOrNull ?: 0,
        today = (raw["today"] as? JsonPrimitive)?.contentOrNull ?: "",
        days = days.map { d ->
            val p = prims(d)
            MonthDayData(
                date = p["date"]?.contentOrNull ?: "",
                done = p["done"]?.intOrNull ?: 0,
                missed = p["missed"]?.intOrNull ?: 0,
                proposed = p["proposed"]?.intOrNull ?: 0,
                human = p["human"]?.intOrNull ?: 0,
                sparkDone = p["spark_done"]?.booleanOrNull == true,
                celebration = p["celebration"]?.booleanOrNull == true,
                exception = p["exception"]?.takeIf { it !is JsonNull }?.contentOrNull,
            )
        },
    )
}
