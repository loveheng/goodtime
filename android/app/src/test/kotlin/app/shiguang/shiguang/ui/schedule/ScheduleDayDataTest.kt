package app.shiguang.shiguang.ui.schedule

import app.shiguang.core.action.NativeSqlRepository
import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import app.shiguang.core.model.SqlRow
import app.shiguang.core.model.SqlStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ScheduleDayData 装配行为测试（Dart _load/DayData 镜像；JdbcSqlStore 真库装配）。 */
class ScheduleDayDataTest {

    private suspend fun freshRepo(): NativeSqlRepository {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        return NativeSqlRepository(store)
    }

    private suspend fun seedBlock(
        repo: NativeSqlRepository,
        date: String,
        startMin: Int,
        endMin: Int,
        status: String = "confirmed",
        isDaySpark: Boolean = false,
        planId: String? = null,
    ): JsonObject = repo.addBlock(buildJsonObject {
        put("date", date)
        put("start_min", startMin)
        put("end_min", endMin)
        put("status", status)
        put("is_day_spark", if (isDaySpark) 1 else 0)
        if (planId != null) put("plan_id", planId)
    })

    @Test
    fun `今日装配 单查询分流与派生 getter 族`() = runTest {
        val repo = freshRepo()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
            put("exceptions", """[{"start":"2026-11-14","end":"2026-11-16","label":"云南行"}]""")
        })
        val plan = repo.addPlan(buildJsonObject { put("title", "写周报") })
        val planId = plan["id"]?.jsonPrimitive?.contentOrNull!!
        val b1 = seedBlock(repo, "2026-11-15", 600, 660, planId = planId)
        val b2 = seedBlock(repo, "2026-11-15", 900, 1000, status = "proposed")
        val b3 = seedBlock(repo, "2026-11-15", 1000, 1010, status = "done", isDaySpark = true)
        val b4 = seedBlock(repo, "2026-11-15", 1100, 1130, status = "melted")
        val b5 = seedBlock(repo, "2026-11-14", 600, 660, status = "missed")
        repo.replaceFixedSlots(JsonArray(listOf(
            buildJsonObject { put("name", "晨会"); putJsonArray("weekdays") { add(7) }; put("start_min", 540); put("end_min", 600) },
            buildJsonObject { put("name", "夜班"); putJsonArray("weekdays") { add(6) }; put("start_min", 1410); put("end_min", 450) },
        )))
        repo.addArtifact(
            buildJsonObject { put("title", "通关卡"); put("badge", "票根"); put("state", "active") },
            bindBlockId = b1["id"]?.jsonPrimitive?.contentOrNull!!,
        )

        val d = loadScheduleDay(repo, LocalDate.of(2026, 11, 15), LocalDateTime.of(2026, 11, 15, 12, 0))
        assertEquals(420, d.wake)
        assertEquals(1380, d.sleepAdj)
        assertTrue(d.isToday)
        assertEquals(4, d.blocks.size, "昨日+今日单查询分流：今日 4 块")
        assertEquals(3, d.visibleBlocks.size, "melted 不渲染")
        assertEquals(b3["id"]?.jsonPrimitive?.contentOrNull, d.spark?.id)
        assertTrue(d.safelineLit, "火种 done → 底线守住")
        assertEquals(
            listOf(b2["id"]?.jsonPrimitive?.contentOrNull),
            d.proposedAi.map { it.id },
        )
        assertEquals(
            listOf(b5["id"]?.jsonPrimitive?.contentOrNull),
            d.leftovers.map { it.id },
            "昨日 missed = 遗留区处置面",
        )
        assertEquals(1, d.fixedOnDate.size)
        assertEquals("晨会", d.fixedOnDate[0].name)
        assertEquals(1, d.fixedSpillover.size, "周六跨午夜 slot 溢入周日")
        val occ = d.occupiedIntervals()
        assertTrue(occ.contains(600 to 660))
        assertTrue(occ.contains(540 to 600), "固定占用投射")
        assertTrue(occ.contains(0 to 450), "前夜溢出段 (0,endMin)")
        assertFalse(occ.contains(1100 to 1130), "melted 不占窗")
        assertEquals("写周报", d.plans[planId]?.title)
        assertEquals(
            "票根",
            d.artifactsByBlock[b1["id"]?.jsonPrimitive?.contentOrNull!!]
                ?.get("badge")?.jsonPrimitive?.contentOrNull,
        )
        assertTrue(d.roam, "例外日覆盖 → 漫游态触发之一")
        assertFalse(d.cleanSlate, "missed 未达断流阈值")
        assertEquals("normal", d.energy)
    }

    @Test
    fun `历史日回看 区间倒挂块恒空（P6 quirk 镜像现状）`() = runTest {
        val repo = freshRepo()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        seedBlock(repo, "2026-11-10", 600, 660)
        // Dart blocksInRange(today-1, selected)：selected 早于昨日 → 区间倒挂 → 空（现状逐字镜像）
        val d = loadScheduleDay(repo, LocalDate.of(2026, 11, 10), LocalDateTime.of(2026, 11, 15, 12, 0))
        assertTrue(d.blocks.isEmpty())
        assertFalse(d.isToday)
    }

    // ---- digest 区管家浮出（B11 拍板 2026-12-27，§8 实现口径：仅今日装载）----

    @Test
    fun `今日 digest 三型浮出装载 孤儿悬空需澄清`() = runTest {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        // 孤儿：无排期块池计划 + updated_at 15 天前（≥7 判龄线）
        val orphan = repo.addPlan(buildJsonObject { put("title", "搁置的旧想法") })
        val orphanId = orphan["id"]?.jsonPrimitive?.contentOrNull!!
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(oldMs(15), orphanId))
        // 悬空：父计划 + 子块曾有 done 史、无未来块、无未决项
        val parent = repo.addPlan(buildJsonObject { put("title", "考证流水线") })
        val parentId = parent["id"]?.jsonPrimitive?.contentOrNull!!
        val child = repo.addPlan(buildJsonObject {
            put("title", "报名")
            put("parent_id", parentId)
        })
        val childId = child["id"]?.jsonPrimitive?.contentOrNull!!
        seedBlock(repo, "2026-11-14", 600, 660, status = "done", planId = childId)
        // 需澄清：未答 open_items + 行龄 15 天前
        val clarify = repo.addPlan(buildJsonObject { put("title", "待澄清项目") })
        val clarifyId = clarify["id"]?.jsonPrimitive?.contentOrNull!!
        repo.patchPlan(clarifyId, buildJsonObject {
            put("open_items", app.shiguang.core.model.Plan.encodeOpenItems(
                listOf(app.shiguang.core.model.OpenItem("预算多少？", answer = null)),
            ))
        }, expectedVersion = null)
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(oldMs(15), clarifyId))

        val d = loadScheduleDay(repo, LocalDate.of(2026, 11, 15), LocalDateTime.of(2026, 11, 15, 12, 0))
        val byKind = d.digestItems.groupBy { it.kind }
        assertEquals(1, byKind[ScheduleDayData.DigestKind.ORPHAN]?.size, "孤儿入浮出（≥7 天判龄）")
        assertEquals("搁置的旧想法", byKind[ScheduleDayData.DigestKind.ORPHAN]?.first()?.plan?.title)
        assertEquals(1, byKind[ScheduleDayData.DigestKind.DANGLING]?.size, "悬空入浮出（三条件全立）")
        assertEquals("考证流水线", byKind[ScheduleDayData.DigestKind.DANGLING]?.first()?.plan?.title)
        assertEquals(1, byKind[ScheduleDayData.DigestKind.CLARIFY]?.size, "需澄清入浮出")
        assertEquals("待澄清项目", byKind[ScheduleDayData.DigestKind.CLARIFY]?.first()?.plan?.title)
        assertNotNull(byKind[ScheduleDayData.DigestKind.CLARIFY]?.first()?.reason, "需澄清带理由串")
    }

    @Test
    fun `历史日回看 digest 恒空（回看不浮出）`() = runTest {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        val orphan = repo.addPlan(buildJsonObject { put("title", "搁置的旧想法") })
        val orphanId = orphan["id"]?.jsonPrimitive?.contentOrNull!!
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(oldMs(15), orphanId))
        // 选历史日（today=11-15，selected=11-10）：账本视图零打扰——digest 不浮出
        val d = loadScheduleDay(repo, LocalDate.of(2026, 11, 10), LocalDateTime.of(2026, 11, 15, 12, 0))
        assertTrue(d.digestItems.isEmpty(), "历史日 digest 恒空")
    }

    private fun oldMs(daysAgo: Long): Long = java.time.Instant.parse(
        LocalDate.parse("2026-11-15").minusDays(daysAgo).toString() + "T08:00:00Z",
    ).toEpochMilli()

    // ---- 单次今日装载 SQL 读次数量化钉（perf-read-scope）----

    @Test
    fun `单次今日装载 读次收敛且行为等价`() = runTest {
        val store = CountingSqlStore(JdbcSqlStore.inMemory())
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
            put("initialized", true)
        })
        val date = "2026-11-15"
        val planIds = (1..4).map { i ->
            repo.addPlan(buildJsonObject { put("title", "计划$i") })["id"]!!.jsonPrimitive.content
        }
        repeat(6) { i ->
            repo.addBlock(buildJsonObject {
                put("date", date)
                put("start_min", 600 + i * 60)
                put("end_min", 650 + i * 60)
                put("status", "confirmed")
                put("plan_id", planIds[i % planIds.size])
            })
        }
        repo.replaceFixedSlots(JsonArray(listOf(
            buildJsonObject {
                put("name", "晨会"); putJsonArray("weekdays") { add(7) }
                put("start_min", 540); put("end_min", 600)
            },
        )))
        store.reset()

        val data = loadScheduleDay(repo, LocalDate.of(2026, 11, 15), LocalDateTime.of(2026, 11, 15, 12, 0))

        assertEquals(6, data.blocks.size)
        assertEquals(4, data.plans.size, "4 个关联计划全量装入")
        assertTrue(data.plans.values.all { it != null }, "批量 plansByIds 不丢计划")
        assertEquals(1, store.settingsReads, "settingsAll 全表读仅一次")
        assertEquals(1, store.plansRawReads, "listPlansRaw(false,null) 仅一次")
        assertEquals(1, store.plansBatchReads, "plans 批量 IN 查询仅一次")
        assertEquals(1, store.artifactsBatchReads, "artifacts 批量 JOIN 查询仅一次")
        assertTrue(store.totalReads <= 10, "单次今日装载总读次 ≤10（实际 ${store.totalReads}）")
    }

    /** 计数型 SqlStore 包装：统计单次装载读次，写透传委托。 */
    private class CountingSqlStore(private val delegate: JdbcSqlStore) : SqlStore by delegate {
        var totalReads = 0
            private set
        var settingsReads = 0
            private set
        var plansRawReads = 0
            private set
        var plansBatchReads = 0
            private set
        var artifactsBatchReads = 0
            private set

        fun reset() {
            totalReads = 0
            settingsReads = 0
            plansRawReads = 0
            plansBatchReads = 0
            artifactsBatchReads = 0
        }

        override suspend fun query(
            table: String,
            columns: List<String>?,
            where: String?,
            args: List<Any?>?,
            orderBy: String?,
            limit: Int?,
        ): List<SqlRow> {
            totalReads++
            if (table == "app_settings") settingsReads++
            if (table == "plans" && where == "archived = 0") plansRawReads++
            if (table == "plans" && where?.startsWith("id IN") == true) plansBatchReads++
            return delegate.query(table, columns, where, args, orderBy, limit)
        }

        override suspend fun rawQuery(sql: String, args: List<Any?>): List<SqlRow> {
            totalReads++
            if (sql.contains("b.id IN")) artifactsBatchReads++
            return delegate.rawQuery(sql, args)
        }
    }
}
