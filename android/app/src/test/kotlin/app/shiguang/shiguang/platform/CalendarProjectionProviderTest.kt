package app.shiguang.shiguang.platform

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * CalendarProjectionProvider 纯 JVM 逻辑对拍（#3 切片 1，镜像 OkWeatherProvider 测试模式）：
 * eventReader seam mock——事件转 human+pinned 阻隔块 / all-day 跳过 / TTL 缓存命中与失效 /
 * 跨日缓存失效 / reader 异常静默降级（不缓存失败）。
 *
 * CalendarContract 真实 reader（readCalendarEvents）为真机/仪器面（JVM 不覆盖，镜像
 * OkWeatherProvider httpFetch 挂真机账——Instances 列语义与 URI 形态待真机核验）。
 */
class CalendarProjectionProviderTest {

    private val base = LocalDateTime.of(2026, 12, 29, 9, 0)

    private fun JsonPrimitive.i(): Int = content.toInt()
    private fun JsonPrimitive.s(): String = content

    @Test
    fun `事件转 human+pinned 阻隔块形状`() = runBlocking {
        val provider = CalendarProjectionProvider(
            eventReader = { listOf(CalendarProjectionProvider.CalendarEvent("团队会议", 600, 660, "工作日历")) },
            now = { base },
        )
        val blocks = provider("2026-12-29")
        assertEquals(1, blocks.size)
        val b = blocks[0]
        assertEquals("2026-12-29", b["date"]!!.let { (it as JsonPrimitive).s() })
        assertEquals(600, b["start_min"]!!.let { (it as JsonPrimitive).i() })
        assertEquals(660, b["end_min"]!!.let { (it as JsonPrimitive).i() })
        // human+pinned confirmed——ProposeHandler.walls 由 source=human 条件纳为硬墙（校验绕行）
        assertEquals("human", b["source"]!!.let { (it as JsonPrimitive).s() })
        assertEquals(1, b["pinned"]!!.let { (it as JsonPrimitive).i() })
        assertEquals("confirmed", b["status"]!!.let { (it as JsonPrimitive).s() })
        assertEquals("团队会议", b["label"]!!.let { (it as JsonPrimitive).s() })
        // _meta 标记（UI 灰底渲染 + get_schedule 搭载识别）
        val meta = b["_meta"] as JsonObject
        assertTrue(meta["calendar_projection"]!!.let { (it as JsonPrimitive).content }.toBooleanStrict())
        assertEquals("工作日历", meta["calendar_name"]!!.let { (it as JsonPrimitive).s() })
    }

    @Test
    fun `all-day 事件跳过（无具体时间窗）`() = runBlocking {
        val provider = CalendarProjectionProvider(
            eventReader = { listOf(
                CalendarProjectionProvider.CalendarEvent("全天差旅", 0, 1440, "工作日历", allDay = true),
                CalendarProjectionProvider.CalendarEvent("普通会议", 600, 660, "工作日历"),
            ) },
            now = { base },
        )
        val blocks = provider("2026-12-29")
        assertEquals(1, blocks.size, "all-day 跳过，仅留普通事件")
        assertEquals("普通会议", blocks[0]["label"]!!.let { (it as JsonPrimitive).s() })
    }

    @Test
    fun `TTL 缓存——同日期二次调用不重读 reader`() = runBlocking {
        var reads = 0
        val provider = CalendarProjectionProvider(
            eventReader = { reads++; listOf(CalendarProjectionProvider.CalendarEvent("会议", 600, 660, "Cal")) },
            now = { base },
        )
        provider("2026-12-29")
        provider("2026-12-29") // TTL 内（同一 now）→ 缓存命中
        assertEquals(1, reads, "同日期 TTL 缓存命中，reader 只读一次")
    }

    @Test
    fun `TTL 过期重读（超 1 小时）`() = runBlocking {
        var reads = 0
        var nowVal = base
        val provider = CalendarProjectionProvider(
            eventReader = { reads++; listOf(CalendarProjectionProvider.CalendarEvent("会议", 600, 660, "Cal")) },
            now = { nowVal },
        )
        provider("2026-12-29")
        nowVal = base.plusHours(2) // 超 TTL
        provider("2026-12-29")
        assertEquals(2, reads, "TTL 过期重读")
    }

    @Test
    fun `跨日期缓存失效重读`() = runBlocking {
        var reads = 0
        val provider = CalendarProjectionProvider(
            eventReader = { reads++; listOf(CalendarProjectionProvider.CalendarEvent("会议", 600, 660, "Cal")) },
            now = { base },
        )
        provider("2026-12-29")
        provider("2026-12-30") // 不同日期 → 缓存未命中重读
        assertEquals(2, reads, "跨日期缓存失效")
    }

    @Test
    fun `reader 异常静默降级 emptyList 且不缓存失败`() = runBlocking {
        var reads = 0
        val provider = CalendarProjectionProvider(
            eventReader = { reads++; throw SecurityException("READ_CALENDAR 未授予") },
            now = { base },
        )
        val blocks = provider("2026-12-29")
        assertEquals(0, blocks.size, "权限未授→静默降级 emptyList（不抛）")
        val blocks2 = provider("2026-12-29") // 失败不缓存 → 重试 reader
        assertEquals(0, blocks2.size)
        assertEquals(2, reads, "失败不缓存失败，下次重试")
    }
}
