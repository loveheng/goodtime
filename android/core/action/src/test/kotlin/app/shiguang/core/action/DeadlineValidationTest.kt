package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A1 回归钉（audit-hardening P0）：deadline/日期非法必须拒 INVALID_REQUEST，不得静默放行。
 * 修复前形态：deadline 校验写 `tryParseIsoDate()==null`（函数返回非空 Boolean，比较恒假）——
 * 垃圾日期（2026-13-45）直通入库；reflow_day 低电量路径对显式非法 date `!!` 崩溃。
 */
class DeadlineValidationTest {

    private suspend fun freshRepo(): NativeSqlRepository {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        return NativeSqlRepository(store)
    }

    private suspend fun freshHandler(): CommandHandler = CommandHandler(freshRepo())

    @Test
    fun `quick_capture 非法 deadline 拒 INVALID_REQUEST`() = runTest {
        val e = assertFailsWith<ActionException> {
            freshHandler().execute(
                ScheduleCommand.QuickCapture(title = "测试", deadline = "2026-13-45"),
                CommandActor.HUMAN,
            )
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(e.message.contains("deadline"), "message=${e.message}")
    }

    @Test
    fun `upsert_plan 非法 deadline 拒 INVALID_REQUEST`() = runTest {
        val e = assertFailsWith<ActionException> {
            freshHandler().execute(
                ScheduleCommand.UpsertPlan(title = "测试", deadline = "2026-13-45"),
                CommandActor.HUMAN,
            )
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(e.message.contains("deadline"), "message=${e.message}")
    }

    @Test
    fun `reflow_day 显式非法 date 拒 INVALID_REQUEST 而非 NPE`() = runTest {
        val repo = freshRepo()
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
            put("today_energy", JsonPrimitive("low"))
        })
        val residual = ScheduleOpsHandler(repo)
        val e = assertFailsWith<ActionException> {
            residual.reflowDay(ScheduleCommand.ReflowDay(date = "2026-13-45"))
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(e.message.contains("date"), "message=${e.message}")
    }
}
