package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.OpenItem
import app.shiguang.core.model.Plan
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 管家数据巡检需澄清派生单测（§8；B11 切片3）：
 * ① open_items 超龄（未答项 + 行 updated_at ≥14 天）② spec 长期空（importance 且
 * estimate ≥180min）③ 任一命中即列（理由串区分）④ 已答项/低阻力 spec 空不判。
 * 时钟钉死：now=2026-11-15T10:00（wake 未设 → 缺省 420 → today=11-15）。
 * 判龄基准=行级 updated_at（addPlan 落 nowMs 实钟——测试 rawUpdate 回写钉死）。
 */
class NeedsClarificationTest {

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

    private suspend fun seedPlan(
        store: JdbcSqlStore,
        repo: NativeSqlRepository,
        title: String,
        daysAgo: Long = 2,
    ): String {
        val p = repo.addPlan(buildJsonObject { put("title", title) })
        val id = (p["id"] as JsonPrimitive).content
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(msOf(daysAgo), id))
        return id
    }

    // ---- ① open_items 超龄 ----------------------------------------------------------

    @Test
    fun pendingItemsStaleTriggersClarification() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val id = seedPlan(store, repo, "搁置澄清", daysAgo = 2)
        repo.patchPlan(id, buildJsonObject {
            put("open_items", Plan.encodeOpenItems(listOf(OpenItem("预算多少？", answer = null)))
            )
        }, expectedVersion = null)
        // patchRow 自动刷 updated_at=nowMs——超龄钉死须在 patch 之后回写
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(msOf(15), id))
        val hits = q.needsClarification(now)
        assertEquals(1, hits.size)
        assertEquals("搁置澄清", hits.first().first.title)
        assertTrue(hits.first().second.contains("澄清"))
    }

    @Test
    fun freshPendingItemsNotFlagged() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val id = seedPlan(store, repo, "新澄清", daysAgo = 3)
        repo.patchPlan(id, buildJsonObject {
            put("open_items", Plan.encodeOpenItems(listOf(OpenItem("预算？", answer = null)))
            )
        }, expectedVersion = null)
        assertEquals(0, q.needsClarification(now).size)
    }

    @Test
    fun allAnsweredItemsNotFlagged() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val id = seedPlan(store, repo, "已澄清", daysAgo = 15)
        repo.patchPlan(id, buildJsonObject {
            put("open_items", Plan.encodeOpenItems(listOf(OpenItem("预算？", answer = "1万")))
            )
        }, expectedVersion = null)
        assertEquals(0, q.needsClarification(now).size) // 已答不判（超龄但无未决）
    }

    // ---- ② spec 长期空（高阻力）-----------------------------------------------------

    @Test
    fun highResistanceBlankSpecTriggers() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        repo.addPlan(buildJsonObject {
            put("title", "硬仗无思路")
            put("importance", 1)
            put("estimate", 240L)
            put("spec", "   ") // 纯空白也算空
        })
        val hits = q.needsClarification(now)
        assertEquals(1, hits.size)
        assertTrue(hits.first().second.contains("spec") || hits.first().second.contains("思路"))
    }

    @Test
    fun lowResistanceBlankSpecNotFlagged() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        repo.addPlan(buildJsonObject {
            put("title", "闲事")
            put("importance", 0)
            put("estimate", 30L)
        })
        assertEquals(0, q.needsClarification(now).size) // 低阻力 spec 空不判（非债务）
    }

    @Test
    fun highResistanceWithSpecNotFlagged() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        repo.addPlan(buildJsonObject {
            put("title", "硬仗有思路")
            put("importance", 1)
            put("estimate", 240L)
            put("spec", "分三步走")
        })
        assertEquals(0, q.needsClarification(now).size)
    }

    // ---- 归档不列 / 理由区分 ---------------------------------------------------------

    @Test
    fun archivedPlansNotListed() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val id = seedPlan(store, repo, "归档澄清", daysAgo = 15)
        repo.patchPlan(id, buildJsonObject {
            put("open_items", Plan.encodeOpenItems(listOf(OpenItem("预算？", answer = null)))
            )
            put("archived", 1)
        }, expectedVersion = null)
        assertEquals(0, q.needsClarification(now).size)
    }

    @Test
    fun reasonsDistinguishTwoPaths() = runTest {
        val (store, pair) = fresh()
        val (repo, q) = pair
        val a = seedPlan(store, repo, "超龄澄清", daysAgo = 2)
        repo.patchPlan(a, buildJsonObject {
            put("open_items", Plan.encodeOpenItems(listOf(OpenItem("预算？", answer = null)))
            )
        }, expectedVersion = null)
        // patch 后回写超龄（patchRow 自动刷 updated_at=nowMs）
        store.rawUpdate("UPDATE plans SET updated_at = ? WHERE id = ?", listOf(msOf(15), a))
        repo.addPlan(buildJsonObject {
            put("title", "空 spec 硬仗")
            put("importance", 1)
            put("estimate", 200L)
        })
        val hits = q.needsClarification(now)
        assertEquals(2, hits.size)
        assertTrue(hits.any { it.second.contains("澄清") })
        assertTrue(hits.any { it.second.contains("思路") })
    }
}