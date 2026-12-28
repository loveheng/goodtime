package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 管家悬空 Dangling 派生单测（§3 概念表/§11 悬空巡检行；B11 切片2）：
 * 三条件全立才判悬空——①子树曾启动史（done/confirmed/missed 后置态）②无未来排期
 * ③无未决 open_items；根计划粒度（子计划不重复列）；proposed 从未启动不计史。
 * 时钟钉死：now=2026-11-15T10:00（wake 未设 → 缺省 420 → today=11-15）。
 */
class DanglingPlanTest {

    private suspend fun fresh(): Pair<JdbcSqlStore, Pair<NativeSqlRepository, ScheduleQueries>> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        return store to (repo to ScheduleQueries(repo))
    }

    private val now = LocalDateTime.parse("2026-11-15T10:00:00")
    private val today = "2026-11-15"

    private suspend fun addPlan(repo: NativeSqlRepository, title: String, parentId: String? = null): String {
        val p = repo.addPlan(buildJsonObject {
            put("title", title)
            if (parentId != null) put("parent_id", parentId)
        })
        return (p["id"] as JsonPrimitive).content
    }

    private suspend fun addBlock(repo: NativeSqlRepository, planId: String, date: String, status: String) {
        repo.addBlock(buildJsonObject {
            put("date", date)
            put("start_min", 600)
            put("end_min", 660)
            put("status", status)
            put("source", "ai")
            put("plan_id", planId)
        })
    }

    // ---- 三条件判定 ----------------------------------------------------------------

    @Test
    fun startedThenStalledRootIsDangling() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "考证流水线")
        val leaf = addPlan(repo, "报名", parentId = root)
        addBlock(repo, leaf, "2026-11-10", "done") // 曾启动史（昨日 done）
        assertEquals(1, q.danglingPlans(now).size) // 无未来块+无未决项 → 悬空
        assertEquals("考证流水线", q.danglingPlans(now).first().title) // 根粒度
    }

    @Test
    fun proposedOnlyIsNotStarted() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "纯提案项目")
        val leaf = addPlan(repo, "叶", parentId = root)
        addBlock(repo, leaf, "2026-11-12", "proposed") // proposed 从未启动
        assertEquals(0, q.danglingPlans(now).size)
    }

    @Test
    fun hasFutureBlockNotDangling() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "在推进项目")
        val leaf = addPlan(repo, "叶", parentId = root)
        addBlock(repo, leaf, "2026-11-10", "done") // 史
        addBlock(repo, leaf, "2026-11-20", "confirmed") // 未来排期 → 不悬空
        assertEquals(0, q.danglingPlans(now).size)
    }

    @Test
    fun pendingOpenItemNotDangling() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "待澄清项目")
        val leaf = addPlan(repo, "叶", parentId = root)
        addBlock(repo, leaf, "2026-11-10", "done") // 史
        repo.patchPlan(leaf, buildJsonObject {
            put("open_items", app.shiguang.core.model.Plan.encodeOpenItems(
                listOf(app.shiguang.core.model.OpenItem("下一步走哪条路？", answer = null)),
            ))
        }, expectedVersion = null)
        assertEquals(0, q.danglingPlans(now).size) // 未决项在手 → 不悬空（AI 该去澄清）
    }

    @Test
    fun answeredOpenItemStillDangling() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "已澄清停滞项目")
        val leaf = addPlan(repo, "叶", parentId = root)
        addBlock(repo, leaf, "2026-11-10", "done") // 史
        repo.patchPlan(leaf, buildJsonObject {
            put("open_items", app.shiguang.core.model.Plan.encodeOpenItems(
                listOf(app.shiguang.core.model.OpenItem("下一步？", answer = "选 A")),
            ))
        }, expectedVersion = null)
        assertEquals(1, q.danglingPlans(now).size) // 已答不算未决 → 仍悬空
    }

    @Test
    fun missedCountsAsStarted() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "断流项目")
        val leaf = addPlan(repo, "叶", parentId = root)
        addBlock(repo, leaf, "2026-11-10", "missed") // confirmed 后置态也是曾启动
        assertEquals(1, q.danglingPlans(now).size)
    }

    @Test
    fun poolPlanWithoutChildrenNotJudged() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        addPlan(repo, "池计划")
        val solo = addPlan(repo, "无子根", parentId = null)
        addBlock(repo, solo, "2026-11-10", "done")
        // 无子树的根不判悬空（§3 措辞「父计划」；孤块史无子树语义）
        assertEquals(0, q.danglingPlans(now).size)
    }

    @Test
    fun childNotListedTwice() = runTest {
        val (_, pair) = fresh()
        val (repo, q) = pair
        val root = addPlan(repo, "根项目")
        val child = addPlan(repo, "子项目", parentId = root)
        addBlock(repo, child, "2026-11-10", "done") // 史挂子
        // 断流警报只挂根粒度——子计划自身不重复列
        assertEquals(1, q.danglingPlans(now).size)
        assertEquals("根项目", q.danglingPlans(now).first().title)
    }
}