package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A4 回归钉（audit-hardening P0）：propose 的 rejectedIdx 必须真实写入——已拒项不得再进
 * ④呼吸律/⑤低电量 重复拒绝，⑥填充率 aiTotal 不得计入已拒块（重叠块时长双重计入）。
 * 修复前形态：rejectedIdx 声明后从未写入（ProposeHandler.kt:190），三处过滤全部失效，
 * 拒绝明细与 free_windows 诊断失真（整单拒兜底保住落库面，明细面坏）。
 */
class ProposeRejectedIdxTest {

    private suspend fun fresh(): Pair<NativeSqlRepository, ProposeHandler> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        return Pair(repo, ProposeHandler(repo))
    }

    private fun rejectionIndexes(e: ActionException): List<Long> =
        (e.data!!["rejections"] as JsonArray)
            .map { (it as JsonObject)["index"]!!.jsonPrimitive.longOrNull!! }

    @Test
    fun `填充率不得计入已拒块 且呼吸律不重复拒绝已拒项`() = runTest {
        val (repo, propose) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        // 三块同窗 540-740（各 200min，两两重叠）：②拒 1、2；已拒块不计 aiTotal 后
        // 200min ≤ 960×60% → 不应再出填充率拒绝（index=-1）；呼吸律不应重复拒 1。
        val items = (0 until 3).map {
            ProposedItemRef(
                planId = null, label = "块$it", startMin = 540, endMin = 740,
                isDaySpark = false, isCelebration = false,
            )
        }
        val e = assertFailsWith<ActionException> {
            propose.propose(ScheduleCommand.ProposeSchedule(date = "2027-01-05", items = items))
        }
        val idx = rejectionIndexes(e)
        assertTrue(idx.none { it == -1L }, "填充率拒绝不应出现（已拒块不应计入 aiTotal）: $idx")
        assertEquals(1, idx.count { it == 1L }, "同 index 重复拒绝（呼吸律未跳过已拒项）: $idx")
    }

    @Test
    fun `低电量不重复拒绝已撞墙的深度块`() = runTest {
        val (repo, propose) = fresh()
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
            put("today_energy", JsonPrimitive("low"))
        })
        repo.addBlock(buildJsonObject {
            put("date", "2027-01-05")
            put("start_min", 540)
            put("end_min", 600)
            put("status", "proposed")
            put("source", "human")
            put("pinned", 0)
        })
        val plan = repo.addPlan(buildJsonObject {
            put("title", "深度活")
            put("energy_level", "deep")
        })
        val planId = (plan["id"] as JsonPrimitive).content
        val e = assertFailsWith<ActionException> {
            propose.propose(ScheduleCommand.ProposeSchedule(
                date = "2027-01-05",
                items = listOf(ProposedItemRef(
                    planId = planId, label = "深度块", startMin = 570, endMin = 690,
                    isDaySpark = false, isCelebration = false,
                )),
            ))
        }
        val idx = rejectionIndexes(e)
        assertEquals(1, idx.count { it == 0L }, "撞墙已拒项不应再被低电量重复拒绝: $idx")
    }
}
