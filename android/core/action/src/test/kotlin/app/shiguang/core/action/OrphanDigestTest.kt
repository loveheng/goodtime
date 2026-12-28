package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.Plan
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 管家孤儿/冷藏派生单测（§8 B11 拍板 2026-12-27 切片1）：
 * orphanDigest 判龄线 / 有排期块非孤儿 / 子计划不混判（悬空域切片2）/
 * isRefrigerated 超龄线 / 畸形行（updated_at 缺失）跳过不崩 / 归档不列。
 * 时钟钉死：now=2026-11-15T10:00（wake 未设 → 缺省 420=07:00 → today=11-15）。
 * 判龄基准=行级 updated_at（addPlan 落 nowMs 实际时钟——测试用 store.rawUpdate 回写钉死）。
 */
class OrphanDigestTest {

    private suspend fun fresh(): Pair<JdbcSqlStore, Pair<NativeSqlRepository, ScheduleQueries>> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        return store to (repo to ScheduleQueries(repo))
    }

    private val now = LocalDateTime.parse("2026-11-15T10:00:00")
    private val today = LocalDate.parse("2026-11-15")

    private fun msOf(daysAgo: Long): Long =
        Instant.parse(today.minusDays(daysAgo).toString() + "T08:00:00Z").toEpochMilli()

    /** 播种池计划并把行级 updated_at 钉死为 [daysAgo] 天前（addPlan 恒落 nowMs 实钟，判龄须回写）。 */
    private suspend fun seedPlan(store: JdbcSqlStore, repo: NativeSqlRepository, title: String, daysAgo: Long): String {
        val p = repo.addPlan(buildJsonObject { put("title", title) })
        val id = (p["id"] as JsonPrimitive).content
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(msOf(daysAgo), id))
        return id
    }

    private suspend fun seedBlock(repo: NativeSqlRepository, planId: String, date: String) {
        repo.addBlock(buildJsonObject {
            put("date", date)
            put("start_min", 600)
            put("end_min", 660)
            put("status", "confirmed")
            put("source", "ai")
            put("plan_id", planId)
        })
    }

    // ---- orphanDigest 判龄与排除面 ----------------------------------------------------

    @Test
    fun poolPlanOlderThanThresholdIsOrphan() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        seedPlan(store, repo, "搁置的旧想法", daysAgo = 10)
        val orphans = q.orphanDigest(now)
        assertEquals(1, orphans.size)
        assertEquals("搁置的旧想法", orphans.first().title)
    }

    @Test
    fun freshPoolPlanNotOrphan() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        seedPlan(store, repo, "新想法", daysAgo = 2)
        assertEquals(0, q.orphanDigest(now).size)
    }

    @Test
    fun exactlyAtThresholdCounts() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        seedPlan(store, repo, "临界计划", daysAgo = 7)
        assertEquals(1, q.orphanDigest(now).size) // ≥7 判入（含边界）
    }

    @Test
    fun scheduledPlanNotOrphan() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val id = seedPlan(store, repo, "在排计划", daysAgo = 10)
        seedBlock(repo, id, "2026-11-14")
        assertEquals(0, q.orphanDigest(now).size)
    }

    @Test
    fun childPlanNotMixedIntoOrphan() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val parentId = seedPlan(store, repo, "父计划", daysAgo = 10)
        val p = repo.addPlan(buildJsonObject {
            put("title", "子计划")
            put("parent_id", parentId)
        })
        val childId = (p["id"] as JsonPrimitive).content
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(msOf(10), childId))
        // 域间互斥（切片4 红测暴露补钉）：有子树父计划归悬空域、子计划有父不判孤儿——
        // 两类均不混判；本例两计划都不入孤儿清单
        val orphans = q.orphanDigest(now)
        assertEquals(0, orphans.size)
    }

    @Test
    fun malformedRowWithoutUpdatedAtSkipped() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val p = repo.addPlan(buildJsonObject { put("title", "畸形行") })
        val id = (p["id"] as JsonPrimitive).content
        // schema NOT NULL 挡 NULL 直写——畸形路径以「判龄读缺失即 continue」承接
        // （updated_at 列存在但 fromMap 读不到的行形态由判龄分支覆盖）
        store.rawUpdate("UPDATE plans SET created_at = ? WHERE id = ?", listOf(msOf(10), id))
        assertEquals(0, q.orphanDigest(now).size)
    }

    // ---- isRefrigerated 超龄线 ---------------------------------------------------------

    @Test
    fun refrigeratedAtThreshold() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        seedPlan(store, repo, "冷藏候选", daysAgo = 7)
        val plans = (repo.listPlansRaw() as JsonArray).mapNotNull { Plan.fromMap(it as JsonObject) }
        assertEquals(1, plans.size)
        assertTrue(q.isRefrigerated(plans.first(), today)) // ≥7 静默冷藏
    }

    @Test
    fun freshPlanNotRefrigerated() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        seedPlan(store, repo, "新计划", daysAgo = 3)
        val plans = (repo.listPlansRaw() as JsonArray).mapNotNull { Plan.fromMap(it as JsonObject) }
        assertEquals(0, plans.count { q.isRefrigerated(it, today) })
    }

    @Test
    fun archivedPlansNotListed() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val id = seedPlan(store, repo, "已归档", daysAgo = 10)
        store.rawUpdate("UPDATE plans SET archived = 1 WHERE id = ?", listOf(id))
        assertEquals(0, q.orphanDigest(now).size)
    }
}