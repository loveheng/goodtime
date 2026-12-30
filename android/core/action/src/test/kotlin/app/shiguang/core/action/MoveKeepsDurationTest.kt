package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * 遗留①回归钉（2026-12-30 拍板 A·move 保时长）：adjust_blocks move 单端给参
 * 按 delta 平移另一端——挪位置不改时长（模拟器实战取证：720-840 仅 move
 * start_min=780 落库 780-840，时长 120→60 静默削半）。resize 保留逐字段 patch。
 */
class MoveKeepsDurationTest {

    private data class Fx(val repo: NativeSqlRepository, val handler: BlockOpsHandler, val blockId: String)

    private suspend fun fixture(): Fx {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        repo.settingsSet(buildJsonObject {
            put("wake_time", "420")
            put("sleep_time", "1380")
        })
        val block = repo.addBlock(buildJsonObject {
            put("date", "2027-01-05")
            put("start_min", 720)
            put("end_min", 840)
            put("status", "proposed")
            put("source", "ai")
            put("pinned", 0)
            put("label", "复验块")
        })
        val id = (block["id"] as JsonPrimitive).content
        return Fx(repo, BlockOpsHandler(repo), id)
    }

    private suspend fun spanOn(repo: NativeSqlRepository, id: String): Pair<Long, Long> {
        val rows = repo.blocksOnDate("2027-01-05") as JsonArray
        val b = rows.map { it as JsonObject }.first { (it["id"] as JsonPrimitive).content == id }
        return (b["start_min"] as JsonPrimitive).long to (b["end_min"] as JsonPrimitive).long
    }

    @Test
    fun `move 仅给 start_min 时 end_min 按 delta 平移保时长`() = runTest {
        val fx = fixture()
        fx.handler.adjustBlocks(ScheduleCommand.AdjustBlocks(action = "move", blockId = fx.blockId, startMin = 780))
        assertEquals(780L to 900L, spanOn(fx.repo, fx.blockId), "时长应保持 120min（delta 平移）")
    }

    @Test
    fun `move 仅给 end_min 时 start_min 按 delta 平移保时长`() = runTest {
        val fx = fixture()
        fx.handler.adjustBlocks(ScheduleCommand.AdjustBlocks(action = "move", blockId = fx.blockId, endMin = 900))
        assertEquals(780L to 900L, spanOn(fx.repo, fx.blockId), "时长应保持 120min（delta 平移）")
    }

    @Test
    fun `move 双端同给行为不变`() = runTest {
        val fx = fixture()
        fx.handler.adjustBlocks(ScheduleCommand.AdjustBlocks(action = "move", blockId = fx.blockId, startMin = 960, endMin = 1080))
        assertEquals(960L to 1080L, spanOn(fx.repo, fx.blockId))
    }

    @Test
    fun `resize 保留逐字段 patch 语义`() = runTest {
        val fx = fixture()
        fx.handler.adjustBlocks(ScheduleCommand.AdjustBlocks(action = "resize", blockId = fx.blockId, startMin = 780))
        assertEquals(780L to 840L, spanOn(fx.repo, fx.blockId), "resize 只改给的一端，另一端不动")
    }

    @Test
    fun `move 平移出睡觉边界仍被静态校验拦`() = runTest {
        val fx = fixture()
        val cmd = ScheduleCommand.AdjustBlocks(action = "move", blockId = fx.blockId, startMin = 1350)
        assertFailsWith<ActionException> { fx.handler.adjustBlocks(cmd) }
    }
}
