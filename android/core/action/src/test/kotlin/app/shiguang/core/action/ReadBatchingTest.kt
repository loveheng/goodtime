package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import app.shiguang.core.model.SqlRow
import app.shiguang.core.model.SqlStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 分片3 读面 N+1 收敛量化钉（perf-read-scope）：
 * - getSchedule/getHistory/weekOverview 计划批量读（plans IN 单次）与固定占用单读；
 * - getSchedule 父链祖先批量预取支撑背景继承；
 * - reflowDay 固定占用单读（原同日重复两次）与计划批量读。
 */
class ReadBatchingTest {

    private class CountingStore(private val delegate: JdbcSqlStore) : SqlStore by delegate {
        var fixedSlotReads = 0
            private set
        var planReads = 0
            private set
        var blockReads = 0
            private set

        fun reset() {
            fixedSlotReads = 0
            planReads = 0
            blockReads = 0
        }

        override suspend fun query(
            table: String,
            columns: List<String>?,
            where: String?,
            args: List<Any?>?,
            orderBy: String?,
            limit: Int?,
        ): List<SqlRow> {
            when (table) {
                "fixed_slots" -> fixedSlotReads++
                "plans" -> planReads++
                "schedule_blocks" -> blockReads++
            }
            return delegate.query(table, columns, where, args, orderBy, limit)
        }
    }

    private suspend fun fresh(): Pair<CountingStore, NativeSqlRepository> {
        val store = CountingStore(JdbcSqlStore.inMemory())
        ShiguangSchema.createAll(store)
        return store to NativeSqlRepository(store)
    }

    private suspend fun seedBlock(
        repo: NativeSqlRepository,
        date: String,
        startMin: Int,
        endMin: Int,
        planId: String? = null,
        label: String? = null,
    ) {
        repo.addBlock(buildJsonObject {
            put("date", date)
            put("start_min", startMin)
            put("end_min", endMin)
            put("status", "confirmed")
            if (planId != null) put("plan_id", planId)
            if (label != null) put("label", label)
        })
    }

    @Test
    fun `getSchedule 跨三天多计划 计划与固定占用各单读`() = runTest {
        val (store, repo) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        val p1 = repo.addPlan(buildJsonObject { put("title", "计划甲") })["id"]!!.jsonPrimitive.content
        val p2 = repo.addPlan(buildJsonObject { put("title", "计划乙") })["id"]!!.jsonPrimitive.content
        seedBlock(repo, "2027-01-05", 600, 660, planId = p1)
        seedBlock(repo, "2027-01-05", 700, 760, planId = p2)
        seedBlock(repo, "2027-01-06", 600, 660, planId = p1)
        seedBlock(repo, "2027-01-07", 600, 660, planId = p2)
        repo.addArtifact(buildJsonObject {
            put("title", "凭证"); put("state", "structured"); put("plan_id", p1)
            put("payload", "{}")
        }, bindBlockId = null)
        repo.replaceFixedSlots(JsonArray(listOf(
            buildJsonObject {
                put("name", "晨会"); putJsonArray("weekdays") { add(2); add(3); add(4) }
                put("start_min", 540); put("end_min", 600)
            },
        )))
        store.reset()

        val out = ScheduleQueries(repo).getSchedule(now = "2027-01-05T09:00:00", days = 3)
        val days = out["days"] as JsonArray
        assertEquals(3, days.size)
        val d0 = days[0] as JsonObject
        val blocks = d0["blocks"] as JsonArray
        assertEquals("计划甲", (blocks[0] as JsonObject)["effective_label"]?.jsonPrimitive?.contentOrNull)
        assertEquals("计划乙", (blocks[1] as JsonObject)["effective_label"]?.jsonPrimitive?.contentOrNull)
        assertEquals(1, store.planReads, "3 天多计划+凭证计划一次 IN 批量读")
        assertEquals(1, store.fixedSlotReads, "固定占用全表仅一次读")
        assertEquals(1, store.blockReads, "视窗块单查询替代逐日 blocksOnDate")
    }

    @Test
    fun `getSchedule 父链祖先批量预取 背景继承仍生效`() = runTest {
        val (store, repo) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        val parent = repo.addPlan(buildJsonObject { put("title", "父计划") })["id"]!!.jsonPrimitive.content
        val child = repo.addPlan(buildJsonObject {
            put("title", "子计划"); put("parent_id", parent)
        })["id"]!!.jsonPrimitive.content
        repo.addBackground(buildJsonObject {
            put("scope", "plan"); put("plan_id", parent); put("content", "父背景")
        })
        seedBlock(repo, "2027-01-05", 600, 660, planId = child)
        store.reset()

        val out = ScheduleQueries(repo).getSchedule(now = "2027-01-05T09:00:00", days = 1)
        assertEquals(2, store.planReads, "初始批量 + 父链一层批量（不逐计划逐跳）")
        val d0 = (out["days"] as JsonArray)[0] as JsonObject
        val plans = d0["backgrounds"]!!.let { it as JsonObject }["plans"] as JsonObject
        val section = plans[child] as JsonObject
        val items = section["items"] as JsonArray
        assertEquals(1, items.size)
        val item = items[0] as JsonObject
        assertEquals("父背景", item["content"]?.jsonPrimitive?.contentOrNull)
        assertEquals("父计划", item["from_plan"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun `getHistory 多计划批量读`() = runTest {
        val (store, repo) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        val ids = (1..3).map { i ->
            repo.addPlan(buildJsonObject { put("title", "计划$i") })["id"]!!.jsonPrimitive.content
        }
        repeat(3) { i ->
            seedBlock(repo, "2027-01-0${i + 2}", 600, 660, planId = ids[i])
            seedBlock(repo, "2027-01-0${i + 2}", 700, 760, planId = ids[(i + 1) % 3])
        }
        store.reset()

        ScheduleQueries(repo).getHistory(now = "2027-01-05T09:00:00", days = 7)
        assertEquals(1, store.planReads, "多计划一次 IN 批量读")
    }

    @Test
    fun `weekOverview 周计划一次批量且固定占用单读`() = runTest {
        val (store, repo) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
        })
        val p1 = repo.addPlan(buildJsonObject { put("title", "周计划甲") })["id"]!!.jsonPrimitive.content
        val p2 = repo.addPlan(buildJsonObject { put("title", "周计划乙") })["id"]!!.jsonPrimitive.content
        seedBlock(repo, "2027-01-04", 600, 660, planId = p1)
        seedBlock(repo, "2027-01-05", 600, 660, planId = p2)
        seedBlock(repo, "2027-01-06", 600, 660, planId = p1)
        repo.replaceFixedSlots(JsonArray(listOf(
            buildJsonObject {
                put("name", "晨会"); putJsonArray("weekdays") { add(1); add(2); add(3) }
                put("start_min", 540); put("end_min", 600)
            },
        )))
        store.reset()

        val out = ScheduleQueries(repo).weekOverview(LocalDate.of(2027, 1, 4))
        val days = out["days"] as JsonArray
        assertEquals(7, days.size)
        val d0 = days[0] as JsonObject
        assertEquals("周计划甲", ((d0["blocks"] as JsonArray)[0] as JsonObject)["effective_label"]?.jsonPrimitive?.contentOrNull)
        assertEquals(1, store.planReads, "周计划一次 IN 批量读")
        assertEquals(1, store.fixedSlotReads, "固定占用全表仅一次读")
        assertEquals(1, store.blockReads, "周块单查询")
    }

    @Test
    fun `reflowDay 固定占用单读与计划批量`() = runTest {
        val (store, repo) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", 420)
            put("sleep_time", 1380)
            put("today_energy", "low")
        })
        val p1 = repo.addPlan(buildJsonObject {
            put("title", "计划甲"); put("min_viable_action", "先写一行")
        })["id"]!!.jsonPrimitive.content
        val p2 = repo.addPlan(buildJsonObject {
            put("title", "计划乙"); put("min_viable_action", "先写一行")
        })["id"]!!.jsonPrimitive.content
        repeat(2) { i ->
            repo.addBlock(buildJsonObject {
                put("date", "2027-01-05")
                put("start_min", 600 + i * 120)
                put("end_min", 700 + i * 120)
                put("status", "proposed")
                put("source", "ai")
                put("plan_id", if (i == 0) p1 else p2)
            })
        }
        repo.replaceFixedSlots(JsonArray(listOf(
            buildJsonObject {
                put("name", "晨会"); putJsonArray("weekdays") { add(2) }
                put("start_min", 540); put("end_min", 600)
            },
        )))
        store.reset()

        ScheduleOpsHandler(repo).reflowDay(ScheduleCommand.ReflowDay(date = "2027-01-05"))
        assertEquals(1, store.fixedSlotReads, "同日固定占用一次取用（原 on_date/spillover 各读一次）")
        assertEquals(1, store.planReads, "可动块计划一次 IN 批量读")
    }
}
