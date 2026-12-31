package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import app.shiguang.core.model.SqlRow
import app.shiguang.core.model.SqlStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 批量读面与装载作用域缓存测试（perf-read-scope）：
 * - plansByIds / artifactsByBlockIds 与逐条读语义等价（含空集、voided、缺失/无凭证块）；
 * - LoadScope 单作用域内对 settingsAll / listPlansRaw 去重，且不影响读面内容。
 */
class BatchReadTest {

    private suspend fun freshRepo(): Pair<JdbcSqlStore, NativeSqlRepository> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        return store to NativeSqlRepository(store)
    }

    @Test
    fun `plansByIds 与逐条 planById 等价 含空集与缺失 id`() = runTest {
        val (_, repo) = freshRepo()
        val p1 = repo.addPlan(buildJsonObject { put("title", "写周报") })
        val p2 = repo.addPlan(buildJsonObject { put("title", "读书") })
        val id1 = p1["id"]!!.jsonPrimitive.content
        val id2 = p2["id"]!!.jsonPrimitive.content

        assertEquals(JsonArray(emptyList()), repo.plansByIds(emptyList()))
        val batch = repo.plansByIds(listOf(id1, "missing", id2)) as JsonArray
        assertEquals(2, batch.size, "缺失 id 不返回行")
        val batchMap = batch.associateBy { (it as JsonObject)["id"]!!.jsonPrimitive.content }
        assertEquals(p1, batchMap[id1])
        assertEquals(p2, batchMap[id2])
        assertEquals(repo.planById(id1), batchMap[id1])
        assertEquals(repo.planById(id2), batchMap[id2])
        assertNull(batchMap["missing"])
    }

    @Test
    fun `artifactsByBlockIds 与逐块 artifactForBlock 等价 含 voided 与无凭证块`() = runTest {
        val (store, repo) = freshRepo()
        suspend fun seedBlock(date: String): String = repo.addBlock(buildJsonObject {
            put("date", date)
            put("start_min", 600)
            put("end_min", 660)
            put("status", "confirmed")
        })["id"]!!.jsonPrimitive.content

        val b1 = seedBlock("2026-11-15")
        val b2 = seedBlock("2026-11-15")
        val b3 = seedBlock("2026-11-15")

        // b1 依次绑定两枚凭证（块侧 artifact_id 单列外键，恒指向最后一枚）
        repo.addArtifact(buildJsonObject {
            put("title", "凭证A"); put("state", "active")
        }, b1)
        val a2 = repo.addArtifact(buildJsonObject {
            put("title", "凭证B"); put("state", "active")
        }, b1)
        // b2 绑定一枚后被 voided
        val a3 = repo.addArtifact(buildJsonObject {
            put("title", "将作废"); put("state", "active")
        }, b2)
        repo.patchArtifact(a3["id"]!!.jsonPrimitive.content, buildJsonObject { put("state", "voided") }, null)
        // b3 无凭证

        assertTrue(repo.artifactsByBlockIds(emptyList()).isEmpty())
        val revBefore = repo.revision.value
        val ids = listOf(b1, b2, b3)
        val batch = repo.artifactsByBlockIds(ids)
        assertEquals(1, batch.size, "仅 b1 有非 voided 凭证")
        assertEquals(repo.artifactForBlock(b1), batch[b1], "与逐块读等价")
        assertEquals(a2["id"]!!.jsonPrimitive.content, (batch[b1] as JsonObject)["id"]!!.jsonPrimitive.content)
        assertNull(batch[b2], "voided 不入表")
        assertNull(batch[b3], "无凭证不入表")
        assertEquals(repo.artifactForBlock(b2), batch[b2])
        assertEquals(repo.artifactForBlock(b3), batch[b3])
        // 纯读不 bump revision
        assertEquals(revBefore, repo.revision.value)
    }

    @Test
    fun `LoadScope 单作用域内去重 settingsAll 与 listPlansRaw`() = runTest {
        val (store, repo) = freshRepo()
        val counting = CountingSqlStore(store)
        val scopedRepo = NativeSqlRepository(counting)
        scopedRepo.settingsSet(buildJsonObject { put("wake_time", JsonPrimitive(420)) })
        scopedRepo.addPlan(buildJsonObject { put("title", "计划1") })
        counting.reset()

        val scope = LoadScope(scopedRepo)
        val queries = ScheduleQueries(scopedRepo, scope = scope)
        repeat(4) { queries.getSettings() }
        repeat(3) { queries.orphanDigest(); queries.danglingPlans(); queries.needsClarification() }

        assertEquals(1, counting.settingsReads, "settingsAll 全表读仅一次")
        assertEquals(1, counting.plansRawReads, "listPlansRaw(false,null) 仅一次")
        // 不跨作用域：新 LoadScope 重新读
        val scope2 = LoadScope(scopedRepo)
        ScheduleQueries(scopedRepo, scope = scope2).getSettings()
        assertEquals(2, counting.settingsReads)
        assertEquals(repo.settingsAll(), scopedRepo.settingsAll(), "缓存不改变读面内容")
    }

    /** 计数型 SqlStore 包装：仅统计读次，写透传委托（测试面量化钉）。 */
    private class CountingSqlStore(private val delegate: JdbcSqlStore) : SqlStore by delegate {
        var settingsReads = 0
            private set
        var plansRawReads = 0
            private set

        fun reset() {
            settingsReads = 0
            plansRawReads = 0
        }

        override suspend fun query(
            table: String,
            columns: List<String>?,
            where: String?,
            args: List<Any?>?,
            orderBy: String?,
            limit: Int?,
        ): List<SqlRow> {
            if (table == "app_settings") settingsReads++
            if (table == "plans" && where == "archived = 0") plansRawReads++
            return delegate.query(table, columns, where, args, orderBy, limit)
        }
    }
}
