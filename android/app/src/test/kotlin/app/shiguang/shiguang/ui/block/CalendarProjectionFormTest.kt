package app.shiguang.shiguang.ui.block

import app.shiguang.core.model.ScheduleBlock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #3 切片 4 回归钉：日历投影标记承载 + 形态判定 + 角标（JVM 纯逻辑）。
 * - ScheduleBlock.calendarProjection 非持久字段：fromMap 解析 _meta.calendar_projection、
 *   toMap 不输出（golden 向量钉 toMap 键集，零波及）；
 * - BlockVisualSpec.resolveForm：CALENDAR_PROJECTION precedence 最高（投影块无论时长/
 *   来源一律灰底，ui-design §37/§10）；
 * - badgeLayout.calendarBadge：📅 外部来源图标挂载判据。
 * Compose 视觉本体（灰底 rendering + 📅 图标）经页面轮像素基线勾稽（P4 像素 diff 管线）。
 */
class CalendarProjectionFormTest {

    private fun block(
        source: String = ScheduleBlock.SOURCE_HUMAN,
        status: String = BlockStatus.CONFIRMED,
        calendarProjection: Boolean = false,
        celebration: Boolean = false,
        startMin: Long = 540,
        endMin: Long = 600,
    ) = ScheduleBlock(
        id = "b1", date = "2026-12-29", startMin = startMin, endMin = endMin,
        planId = null, label = "团队会议", source = source, pinned = calendarProjection,
        status = status, postponeCount = 0, executionQuality = ScheduleBlock.QUALITY_FULL,
        isDaySpark = false, isCelebration = celebration,
        createdAt = null, updatedAt = null, version = 1,
        calendarProjection = calendarProjection,
    )

    // ── fromMap 解析 _meta.calendar_projection（非持久字段）──

    @Test
    fun `fromMap 解析 _meta calendar_projection 标记`() {
        val withMeta = Json.parseToJsonElement(
            """{"id":"b1","date":"2026-12-29","start_min":540,"end_min":600,"source":"human","pinned":1,"status":"confirmed","label":"团队会议","_meta":{"calendar_projection":true,"calendar_name":"工作日历"}}"""
        ) as JsonObject
        assertTrue(ScheduleBlock.fromMap(withMeta).calendarProjection, "_meta.calendar_projection=true → 字段 true")
        // 无 _meta（普通 DB 行）→ 默认 false
        val noMeta = Json.parseToJsonElement(
            """{"id":"b2","date":"2026-12-29","start_min":540,"end_min":600,"source":"ai","pinned":0,"status":"proposed"}"""
        ) as JsonObject
        assertFalse(ScheduleBlock.fromMap(noMeta).calendarProjection, "无 _meta → 默认 false")
    }

    @Test
    fun `toMap 不输出 calendarProjection（非持久字段 golden 零波及）`() {
        val map = block(calendarProjection = true).toMap()
        assertFalse("calendarProjection" in map.keys, "非持久字段不进 toMap——golden 向量钉 toMap 键集零波及")
        assertFalse("_meta" in map.keys, "_meta 也不进 toMap（纯内存标记）")
    }

    // ── 形态判定：CALENDAR_PROJECTION precedence 最高 ──

    @Test
    fun `投影块形态 precedence 最高——压过庆祝与 human`() {
        // 投影块（human+confirmed）→ CALENDAR_PROJECTION（非 HUMAN）
        assertEquals(
            BlockForm.CALENDAR_PROJECTION,
            BlockVisualSpec.resolveForm(block(calendarProjection = true), null, false, false),
        )
        // 投影块同时 isCelebration（极端共存）→ 仍 CALENDAR_PROJECTION（precedence 最高）
        assertEquals(
            BlockForm.CALENDAR_PROJECTION,
            BlockVisualSpec.resolveForm(block(calendarProjection = true, celebration = true), null, false, false),
        )
        // 非投影 human 块 → HUMAN（既有判定不变）
        assertEquals(
            BlockForm.HUMAN,
            BlockVisualSpec.resolveForm(block(calendarProjection = false), null, false, false),
        )
    }

    @Test
    fun `badgeLayout calendarBadge 随 calendarProjection 挂载`() {
        assertTrue(
            BlockVisualSpec.badgeLayout(block(calendarProjection = true)).calendarBadge,
            "投影块挂 📅 外部来源图标",
        )
        assertFalse(
            BlockVisualSpec.badgeLayout(block(calendarProjection = false)).calendarBadge,
            "非投影块无 📅 图标",
        )
    }
}
