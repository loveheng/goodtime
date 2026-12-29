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
 * #3 切片 2 回归钉：日历投影硬墙注入——hook 返回的 human+pinned 阻隔块自动纳入
 * ProposeHandler.walls（§4：校验引擎视其为不可穿透硬墙，AI 排程自动绕行）。
 * 三用例：撞投影窗整单拒 / 避开投影窗正常落库 / hook 空（静默降级态）校验照常。
 * 镜像 ProposeRejectedIdxTest 范式（JdbcSqlStore 真库 + rejectionIndexes 断言）。
 */
class ProposeCalendarProjectionTest {

    private suspend fun freshWithProjection(
        projection: suspend (date: String) -> List<JsonObject>,
    ): Pair<NativeSqlRepository, ProposeHandler> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        return Pair(repo, ProposeHandler(repo, calendarProjection = projection))
    }

    private fun rejectionIndexes(e: ActionException): List<Long> =
        (e.data!!["rejections"] as JsonArray)
            .map { (it as JsonObject)["index"]!!.jsonPrimitive.longOrNull!! }

    /** 投影阻隔块（human+pinned confirmed，CalendarProjectionProvider 输出同形）。 */
    private fun projectionBlock(startMin: Int, endMin: Int, label: String): JsonObject = buildJsonObject {
        put("date", "2027-01-05")
        put("start_min", startMin)
        put("end_min", endMin)
        put("source", "human")
        put("pinned", 1)
        put("status", "confirmed")
        put("label", label)
    }

    @Test
    fun `AI 提案撞投影窗整单拒（硬墙绕行）`() = runTest {
        val (repo, propose) = freshWithProjection { listOf(projectionBlock(600, 660, "团队会议")) }
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        // 提案项 630-690 与投影块 600-660 重叠 → 撞不可穿透占用拒
        val items = listOf(
            ProposedItemRef(planId = null, label = "任务", startMin = 630, endMin = 690, isDaySpark = false, isCelebration = false),
        )
        val e = assertFailsWith<ActionException> {
            propose.propose(ScheduleCommand.ProposeSchedule(date = "2027-01-05", items = items))
        }
        assertEquals(ActionErrorCode.SCHEDULE_REJECTED, e.code)
        val idx = rejectionIndexes(e)
        assertTrue(idx.any { it == 0L }, "撞投影窗提案项应被拒: $idx")
    }

    @Test
    fun `避开投影窗的提案正常落库（投影不误伤）`() = runTest {
        val (repo, propose) = freshWithProjection { listOf(projectionBlock(600, 660, "团队会议")) }
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        // 提案项 700-760 避开投影块 600-660 → 校验过，正常落库
        val items = listOf(
            ProposedItemRef(planId = null, label = "任务", startMin = 700, endMin = 760, isDaySpark = false, isCelebration = false),
        )
        val r = propose.propose(ScheduleCommand.ProposeSchedule(date = "2027-01-05", items = items))
        assertEquals("propose_schedule", r.op)
        val blocks = (r.data!!["blocks"] as JsonArray)
        assertEquals(1, blocks.size, "正常落库 1 块")
        // 投影块不在落库结果中（纯内存，不落库——§4 零存储污染）
        val onDate = (repo.blocksOnDate("2027-01-05") as JsonArray).map { it as JsonObject }
        assertEquals(1, onDate.size, "库中仅提案块，投影不落库")
        assertEquals("ai", onDate[0]["source"]!!.jsonPrimitive.content)
    }

    @Test
    fun `hook 返回空（静默降级态）——校验照常零波及`() = runTest {
        val (repo, propose) = freshWithProjection { emptyList() }
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        val items = listOf(
            ProposedItemRef(planId = null, label = "任务", startMin = 600, endMin = 660, isDaySpark = false, isCelebration = false),
        )
        val r = propose.propose(ScheduleCommand.ProposeSchedule(date = "2027-01-05", items = items))
        assertEquals("propose_schedule", r.op, "降级态（空投影）不影响校验")
    }
}
