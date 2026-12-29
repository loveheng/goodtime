package app.shiguang.shiguang.platform

import android.content.Context
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 系统日历只读投影平台件（#3，schedule-app §4/§11「日历投影」）：读当天/明天系统
 * 日历事件→纯内存投影为 human+pinned 阻隔块（不入 SQLite；校验引擎视其为不可穿透
 * 硬墙，AI 排程自动绕行；重启/日变更高即重读；权限失败静默降级）。
 *
 * 挂载点 = NativeToolFace calendarProjection hook（AppContainer 注入；hook 契约
 * suspend (String date) -> List<JsonObject>）。与 OkWeatherProvider 同构（seam+TTL+
 * 静默降级）但本质差异：天气机械层无感（只进 AI 推理），日历投影进机械校验当硬墙
 * （ProposeHandler.walls 由 source=human/pinned 派生）。
 *
 * eventReader seam 镜像 OkWeatherProvider fetchImpl（测试 seam）：真实=readCalendarEvents
 * （CalendarContract，需 READ_CALENDAR 运行时权限，AppContainer 闭包注入 Context），
 * 测试=mock。权限未授（SecurityException）/查询失败→emptyList（静默降级不抛不缓存失败）。
 *
 * all-day 事件跳过（无具体时间窗，§4 阻隔块模型不适用——挂后续拍板）。
 */
class CalendarProjectionProvider(
    /** 事件读取 seam（测试 seam）；AppContainer 注入真实 readCalendarEvents(context,·)。 */
    private val eventReader: suspend (date: String) -> List<CalendarEvent>,
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
) {

    /** TTL：内存缓存不落库（重启/日变更高即重读，§11 天气同款）。 */
    private val ttl = Duration.ofHours(1)

    private var cacheDate: String? = null
    private var cacheAt: LocalDateTime? = null
    private var cacheBlocks: List<JsonObject>? = null

    /**
     * 指定日投影阻隔块（human+pinned confirmed 形状，可直接并入 ProposeHandler
     * walls 校验绕行）；权限未授/查询失败→emptyList（静默降级）。
     */
    suspend operator fun invoke(date: String): List<JsonObject> {
        val at = now()
        val cached = cacheBlocks
        val cachedAt = cacheAt
        if (cached != null && cacheDate == date && cachedAt != null &&
            Duration.between(cachedAt, at) < ttl
        ) {
            return cached
        }
        return try {
            val blocks = eventReader(date).mapNotNull { eventToBlock(it, date) }
            cacheDate = date
            cacheAt = at
            cacheBlocks = blocks
            blocks
        } catch (e: Exception) {
            // DEGRADE: [calendar_unavailable] 权限未授/CalendarContract 查询失败——静默降级（§11），不缓存失败
            ShiguangLog.d("calendar", "[DEGRADE][calendar_unavailable] ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    /** 事件→阻隔块（human+pinned confirmed；_meta 标记供 UI 灰底渲染与 get_schedule 搭载识别）。 */
    private fun eventToBlock(e: CalendarEvent, date: String): JsonObject? {
        if (e.allDay) return null // all-day 无具体时间窗，阻隔块模型不适用
        return buildJsonObject {
            put("date", date)
            put("start_min", e.startMin)
            put("end_min", e.endMin)
            put("source", "human")
            put("pinned", 1)
            put("status", "confirmed")
            put("label", e.title)
            put("_meta", buildJsonObject {
                put("calendar_projection", true)
                put("calendar_name", e.calendarName)
            })
        }
    }

    /** 原始日历事件（reader seam 输出；JVM 纯数据，无 Android 依赖可单测）。 */
    data class CalendarEvent(
        val title: String,
        val startMin: Int,
        val endMin: Int,
        val calendarName: String,
        val allDay: Boolean = false,
    )
}

/**
 * CalendarContract 真实 reader（Android 平台能力；需 READ_CALENDAR 运行时权限）。
 * 权限未授抛 SecurityException（CalendarProjectionProvider catch→静默降级）。
 * Instances 查询（RRULE 循环事件已展开为具体实例）；时间窗=指定日 00:00 至次日 00:00。
 *
 * 真机/仪器测试面（JVM 单测不覆盖，镜像 OkWeatherProvider httpFetch 挂真机账）：
 * UNCERTAIN: Instances.START_MINUTE/END_MINUTE 列语义（epoch 毫秒 vs 日内分钟）与
 * buildContentUri 时间范围 URI 形态待真机核验——当前按 epoch 毫秒转换日内分钟。
 */
internal suspend fun readCalendarEvents(
    context: Context,
    date: String,
): List<CalendarProjectionProvider.CalendarEvent> = withContext(Dispatchers.IO) {
    val zone = ZoneId.systemDefault()
    val dayStart = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = dayStart + 24L * 60 * 60 * 1000
    // Instances/when 时间范围查询（URI: content://com.android.calendar/instances/when/<begin>/<end>）
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        .appendPath(dayStart.toString())
        .appendPath(dayEnd.toString())
        .build()
    val projection = arrayOf(
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.START_MINUTE,
        CalendarContract.Instances.END_MINUTE,
        CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
    )
    val out = mutableListOf<CalendarProjectionProvider.CalendarEvent>()
    context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
        val iTitle = c.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
        val iStart = c.getColumnIndexOrThrow(CalendarContract.Instances.START_MINUTE)
        val iEnd = c.getColumnIndexOrThrow(CalendarContract.Instances.END_MINUTE)
        val iAllDay = c.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
        val iCal = c.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
        while (c.moveToNext()) {
            // UNCERTAIN: START_MINUTE 按 epoch 毫秒解读（列名误导，实为 epoch ms）——转日内分钟
            val startEpoch = c.getLong(iStart)
            val endEpoch = c.getLong(iEnd)
            out += CalendarProjectionProvider.CalendarEvent(
                title = c.getString(iTitle) ?: "",
                startMin = ((startEpoch - dayStart) / 60000L).toInt(),
                endMin = ((endEpoch - dayStart) / 60000L).toInt(),
                calendarName = c.getString(iCal) ?: "",
                allDay = c.getInt(iAllDay) == 1,
            )
        }
    }
    out
}
