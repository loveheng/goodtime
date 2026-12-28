package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ScheduleBlock
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A5 回归钉（audit-hardening P0）：swap_block 换乘=块侧整行重建，必须
 * ① 保留块级字段（label/execution_quality/is_day_spark/postpone_count）；
 * ② delete+insert 单事务（中途失败整体回滚不丢原块——故障注入面 JVM 测试不可达，
 *    原子性靠 transaction 包裹与全量回归守护）；
 * ③ 尊重 expectedVersion CAS（对齐 postpone 口径）。
 * 修复前形态：applySwap 先 deleteBlock 再 addBlock（无事务），新块只带
 * date/start/end/plan_id/source/status 六键，SwapBlock.expectedVersion 被完全忽略。
 */
class SwapBlockGuardTest {

    private data class Fx(val repo: NativeSqlRepository, val residual: ScheduleOpsHandler, val blockId: String, val lightId: String)

    private suspend fun fixture(): Fx {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        val deep = repo.addPlan(buildJsonObject {
            put("title", "重活")
            put("energy_level", "deep")
        })
        val light = repo.addPlan(buildJsonObject {
            put("title", "轻松事")
            put("energy_level", "light")
            put("tool_required", "anywhere")
        })
        val deepId = (deep["id"] as JsonPrimitive).content
        val lightId = (light["id"] as JsonPrimitive).content
        val block = repo.addBlock(buildJsonObject {
            put("date", "2027-01-05")
            put("start_min", 540)
            put("end_min", 600)
            put("status", "proposed")
            put("source", "ai")
            put("pinned", 0)
            put("plan_id", deepId)
            put("label", "原行动")
            put("execution_quality", "spark")
            put("is_day_spark", 1)
            put("postpone_count", 2)
        })
        val blockId = (block["id"] as JsonPrimitive).content
        return Fx(repo, ScheduleOpsHandler(repo), blockId, lightId)
    }

    private suspend fun blockOn(repo: NativeSqlRepository): ScheduleBlock {
        val rows = repo.blocksOnDate("2027-01-05") as JsonArray
        assertEquals(1, rows.size, "换乘后当日应恰一块（原块删+新块增）")
        return ScheduleBlock.fromMap(rows.first() as JsonObject)
    }

    @Test
    fun `swap 保留块级字段且换绑候选计划`() = runTest {
        val fx = fixture()
        fx.residual.swapBlock(ScheduleCommand.SwapBlock(id = fx.blockId, targetPlanId = fx.lightId))
        val nb = blockOn(fx.repo)
        assertEquals(fx.lightId, nb.planId, "应换绑到候选 light 计划")
        assertEquals("原行动", nb.label, "label 应随行保留")
        assertEquals("spark", nb.executionQuality, "execution_quality 应随行保留")
        assertEquals(true, nb.isDaySpark, "is_day_spark 应随行保留")
        assertEquals(2L, nb.postponeCount, "postpone_count 应随行保留")
    }

    @Test
    fun `swap 尊重 expectedVersion CAS`() = runTest {
        val fx = fixture()
        val e = assertFailsWith<ActionException> {
            fx.residual.swapBlock(ScheduleCommand.SwapBlock(id = fx.blockId, expectedVersion = 9L, targetPlanId = fx.lightId))
        }
        assertEquals(ActionErrorCode.VERSION_CONFLICT, e.code)
        // 正确版本照常放行（防过修）：冲突拒绝不得误伤正常换乘
        fx.residual.swapBlock(ScheduleCommand.SwapBlock(id = fx.blockId, expectedVersion = 0L, targetPlanId = fx.lightId))
        assertEquals(fx.lightId, blockOn(fx.repo).planId)
    }
}
