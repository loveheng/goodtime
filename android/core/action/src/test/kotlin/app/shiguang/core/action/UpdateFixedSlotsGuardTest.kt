package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A2 回归钉（audit-hardening P0）：update_fixed_slots=整单原子替换，缺 slots 键/显式 null
 * 必须拒 INVALID_REQUEST，不得缺省空表静默清空一周节奏；显式 [] 保持合法=清空（设计「空表合法」，
 * 自由职业预设）。修复前形态：codec 对缺键默认 JsonArray(emptyList())，一次误用即清空全部固定占用。
 */
class UpdateFixedSlotsGuardTest {

    private suspend fun freshRepo(): NativeSqlRepository {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        return NativeSqlRepository(store)
    }

    @Test
    fun `缺 slots 键拒 INVALID_REQUEST`() {
        val e = assertFailsWith<ActionException> {
            ScheduleCommandCodec.fromJson(buildJsonObject { put("op", "update_fixed_slots") })
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(e.message.contains("slots"), "message=${e.message}")
    }

    @Test
    fun `显式 null slots 拒 INVALID_REQUEST`() {
        val e = assertFailsWith<ActionException> {
            ScheduleCommandCodec.fromJson(buildJsonObject {
                put("op", "update_fixed_slots")
                put("slots", JsonNull)
            })
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(e.message.contains("slots"), "message=${e.message}")
    }

    @Test
    fun `显式空数组合法 整单清空不受影响`() = runTest {
        val repo = freshRepo()
        repo.replaceFixedSlots(JsonArray(listOf(buildJsonObject {
            put("name", "工作")
            put("weekdays", JsonArray(listOf(JsonPrimitive(1))))
            put("start_min", 540)
            put("end_min", 720)
        })))
        assertEquals(1, (repo.listFixedSlots() as? JsonArray)?.size ?: -1)
        val handler = CommandHandler(repo)
        handler.execute(ScheduleCommand.UpdateFixedSlots(slots = emptyList()), CommandActor.HUMAN)
        assertEquals(0, (repo.listFixedSlots() as? JsonArray)?.size ?: -1)
    }
}
