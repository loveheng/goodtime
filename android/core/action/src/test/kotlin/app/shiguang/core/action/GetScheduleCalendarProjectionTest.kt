package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #3 切片 3 回归钉：get_schedule 日历投影搭载（§4/§1.6）——投影块并入 days[].blocks
 * （_meta.calendar_projection 标记供 UI 灰底渲染识别；source=human 自动纳水位线
 * occupied 墙，AI 先读后排视同硬墙占用）；hook 缺席零波及（旧行为不变）。
 * 镜像 ProposeCalendarProjectionTest 范式（JdbcSqlStore 真库）。
 */
class GetScheduleCalendarProjectionTest {

    private suspend fun freshWithProjection(
        projection: (suspend (date: String) -> List<JsonObject>)?,
    ): Pair<NativeSqlRepository, ScheduleQueries> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        return Pair(repo, ScheduleQueries(repo, calendarProjection = projection))
    }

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
    fun `投影块搭载 days 且带 calendar_projection 标记`() = runTest {
        val (repo, queries) = freshWithProjection { iso ->
            if (iso == "2027-01-05") listOf(projectionBlock(600, 660, "团队会议")) else emptyList()
        }
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        val out = queries.getSchedule(now = "2027-01-05T09:00:00", days = 1)
        val days = out["days"] as JsonArray
        val day0 = days[0] as JsonObject
        val blocks = day0["blocks"] as JsonArray
        assertEquals(1, blocks.size, "投影块搭载进 days[].blocks")
        val b = blocks[0] as JsonObject
        assertEquals("团队会议", b["label"]!!.jsonPrimitive.content)
        // _meta.calendar_projection 标记（UI 灰底渲染判据）
        val meta = b["_meta"] as JsonObject
        assertTrue(meta["calendar_projection"]!!.jsonPrimitive.content.toBooleanStrict())
        // 纯内存零存储污染：投影不落库
        val onDate = (repo.blocksOnDate("2027-01-05") as JsonArray)
        assertEquals(0, onDate.size, "投影不落库（§4 零存储污染）")
    }

    @Test
    fun `投影块纳水位线——free_minutes 扣减投影占用`() = runTest {
        // 无投影基线：free_minutes = 960（wake 420 → sleep 1380，无占用）
        val (_, queriesNoProj) = freshWithProjection(null)
        val baseOut = queriesNoProj.getSchedule(now = "2027-01-05T09:00:00", days = 1)
        val baseFree = (baseOut["days"] as JsonArray)[0].let { (it as JsonObject)["free_minutes"]!! }
            .let { (it as JsonPrimitive).content.toInt() }
        assertEquals(960, baseFree, "无占用基线 free_minutes=960")
        // 有投影：60min 投影块（600-660）→ free_minutes 扣减 60
        val (_, queriesProj) = freshWithProjection { listOf(projectionBlock(600, 660, "团队会议")) }
        val projOut = queriesProj.getSchedule(now = "2027-01-05T09:00:00", days = 1)
        val projFree = (projOut["days"] as JsonArray)[0].let { (it as JsonObject)["free_minutes"]!! }
            .let { (it as JsonPrimitive).content.toInt() }
        assertEquals(900, projFree, "投影块纳 occupied 墙——free_minutes 扣减 60（AI 视同硬墙）")
    }

    @Test
    fun `hook 缺席零波及——get_schedule 旧行为不变`() = runTest {
        val (repo, queries) = freshWithProjection(null)
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        repo.addBlock(buildJsonObject {
            put("date", "2027-01-05")
            put("start_min", 600)
            put("end_min", 660)
            put("status", "proposed")
            put("source", "ai")
            put("pinned", 0)
        })
        val out = queries.getSchedule(now = "2027-01-05T09:00:00", days = 1)
        val blocks = (out["days"] as JsonArray)[0].let { (it as JsonObject)["blocks"]!! } as JsonArray
        assertEquals(1, blocks.size, "hook 缺席仅库中块（零波及）")
        assertEquals("ai", blocks[0].let { (it as JsonObject)["source"]!! }.jsonPrimitive.content)
    }
}
