package app.shiguang.core.model

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 时间基准向量五点中 DST 跳变与时区骤变两点的 Kotlin 销项
 * （rules.dst_timezone_defer 挂账清偿，2026-12-30；§10 决定 6 时钟语义）。
 *
 * 作息日判定是**壁钟语义**（scheduleDayOf 吃 LocalDateTime，分钟 < wake → 前一日历日）：
 * DST 折叠/回拨与时区骤变只改变「同一物理时刻的壁钟读数」，判定本身零特殊分支。
 * 本测试以 java.time.ZonedDateTime 人工构造 2026 美国 DST 边界（春跳 03-08 / 秋回 11-01）
 * 与 Asia/Shanghai→UTC 骤变时刻，钉住 instant→壁钟→作息日 的换算不变量。
 */
class ScheduleDayDstTimezoneTest {

    private val ny = ZoneId.of("America/New_York")

    // ---- DST 春跳（America/New_York 2026-03-08 02:00→03:00，墙钟缺 02:00–02:59）----

    @Test
    fun `春跳前最后一分钟仍属前一日`() {
        val wall = ZonedDateTime.of(2026, 3, 8, 1, 59, 0, 0, ny).toLocalDateTime()
        assertEquals(119, ScheduleDay.minutesOfDay(wall)) // 01:59 = 119min < wake 120
        assertEquals(LocalDateTime.parse("2026-03-08T01:59"), wall)
        assertEquals(java.time.LocalDate.parse("2026-03-07"), ScheduleDay.scheduleDayOf(wall, 120))
    }

    @Test
    fun `春跳后壁钟直落 03 点属当日`() {
        val wall = ZonedDateTime.of(2026, 3, 8, 3, 0, 0, 0, ny).toLocalDateTime()
        assertEquals(LocalDateTime.parse("2026-03-08T03:00"), wall)
        assertEquals(java.time.LocalDate.parse("2026-03-08"), ScheduleDay.scheduleDayOf(wall, 120))
    }

    @Test
    fun `春跳缺口壁钟 02 点 30 被前推 1h 解析为 03 点 30`() {
        // java.time 对 gap 的既定解析：本地时刻前推 gap 时长（02:30→03:30 EDT）。
        // 人工过目：不回绕、不报错——作息日判定吃解析后的壁钟，无缺口特殊分支。
        val wall = ZonedDateTime.of(2026, 3, 8, 2, 30, 0, 0, ny).toLocalDateTime()
        assertEquals(LocalDateTime.parse("2026-03-08T03:30"), wall)
        assertEquals(java.time.LocalDate.parse("2026-03-08"), ScheduleDay.scheduleDayOf(wall, 210))
    }

    // ---- DST 秋回（America/New_York 2026-11-01 02:00 重复出现，墙钟歧义小时）----

    @Test
    fun `秋回重复小时内两个物理时刻同作息日（壁钟语义对重复小时免疫）`() {
        // of() 对歧义壁钟解析为较早 offset（EDT，-04:00）；同壁钟的另一物理时刻
        // （1h 后，EST -05:00）须用 ofInstant 构造。两者壁钟读数相同 → 同作息日。
        val first = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, ny)
        val second = ZonedDateTime.ofInstant(
            first.toInstant().plusSeconds(3600),
            ny,
        )
        assertEquals(first.toLocalDateTime(), second.toLocalDateTime(), "重复小时两物理时刻壁钟同读数")
        assertEquals(-4 * 3600, first.offset.totalSeconds)
        assertEquals(-5 * 3600, second.offset.totalSeconds)
        assertEquals(
            java.time.LocalDate.parse("2026-10-31"),
            ScheduleDay.scheduleDayOf(first.toLocalDateTime(), 120),
        )
        assertEquals(
            java.time.LocalDate.parse("2026-10-31"),
            ScheduleDay.scheduleDayOf(second.toLocalDateTime(), 120),
        )
    }

    // ---- 时区骤变（Asia/Shanghai → UTC，壁钟瞬间回退 8h）----

    @Test
    fun `同一物理时刻上海与 UTC 的作息日读数相差一日`() {
        // 用户上海壁钟 12-30 08:00（≥wake 420 → 当日）；落地 UTC 同一物理时刻
        // 壁钟 12-30 00:00（<wake → 前一日 12-29）。设计语义=当地时区壁钟判定，
        // 骤变即作息日翻转——这是既定口径而非缺陷（ACTION_TIME_CHANGED 重算）。
        val instant = ZonedDateTime.of(2026, 12, 30, 8, 0, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant()
        val sh = instant.atZone(ZoneId.of("Asia/Shanghai")).toLocalDateTime()
        val utc = instant.atZone(ZoneId.of("UTC")).toLocalDateTime()
        assertEquals(LocalDateTime.parse("2026-12-30T08:00"), sh)
        assertEquals(LocalDateTime.parse("2026-12-30T00:00"), utc)
        assertEquals(java.time.LocalDate.parse("2026-12-30"), ScheduleDay.scheduleDayOf(sh, 420))
        assertEquals(java.time.LocalDate.parse("2026-12-29"), ScheduleDay.scheduleDayOf(utc, 420))
    }

    // ---- 边界护栏：非法缺口时刻经 ZonedDateTime 规范化不炸 ----

    @Test
    fun `春跳缺口任意秒级输入按解析后壁钟折叠判定`() {
        // 分钟粒度口径（rules.schedule_day：秒不参与）——gap 内秒级输入统一
        // 前推解析，判定吃分钟。02:59:59 → 03:59:59，wake=180 → 当日。
        val wall = ZonedDateTime.of(2026, 3, 8, 2, 59, 59, 0, ny).toLocalDateTime()
        assertEquals(LocalDateTime.parse("2026-03-08T03:59:59"), wall)
        assertEquals(java.time.LocalDate.parse("2026-03-08"), ScheduleDay.scheduleDayOf(wall, 180))
    }

    @Test
    fun `UTC 无 DST——对照面恒无跳变`() {
        val a = ZonedDateTime.of(2026, 3, 8, 2, 30, 0, 0, ZoneId.of("UTC")).toLocalDateTime()
        assertEquals(LocalDateTime.parse("2026-03-08T02:30"), a, "UTC 无 gap，02:30 原样保留")
    }

    @Test
    fun `春跳缺口解析结果永不落在缺口小时（防回绕改静默作息日判定面）`() {
        // 护栏：gap 解析是「前推」而非「回绕」——解析结果不落 02:xx。
        val wall = ZonedDateTime.of(2026, 3, 8, 2, 30, 0, 0, ny).toLocalDateTime()
        assertTrue(wall.hour != 2, "gap 壁钟解析不得回绕进缺口小时（got ${wall.hour} 点）")
        assertEquals(3, wall.hour)
    }
}
