package app.shiguang.core.mcp

import app.shiguang.core.action.NativeSqlRepository
import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 可见性声明回归钉子（goodhub 契约 `_meta.goodhub.visibility`）：
 * 读工具显式 shared（宿主聚合面可见）/ 写工具缺省 = default-deny PRIVATE。
 * 撤 [NativeToolFace] 装载处注入即红——防「接入方漏声明 → 宿主网关目录全数消失」复发
 * （2026-12-20 goodhub×shiguang 整合测试实证：14 工具无声明 → PC 网关目录 shiguang__ 命中 0；
 *   2026-12-30 v8 起十五工具——upsert_plan_note 进工具面）。
 */
class ToolVisibilityDeclarationTest {

    private suspend fun schemasByName(): Map<String, JsonObject> {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val face = NativeToolFace(NativeSqlRepository(store), now = { LocalDateTime.parse("2026-12-20T09:00:00") })
        return face.schemas().associateBy { it["name"]!!.jsonPrimitive.content }
    }

    private fun visibilityOf(schemas: Map<String, JsonObject>, name: String): String? {
        val meta = schemas[name]?.get("_meta")?.jsonObject ?: return null
        val goodhub = meta["goodhub"]?.jsonObject ?: return null
        return goodhub["visibility"]?.jsonPrimitive?.contentOrNull
    }

    @Test
    fun `读工具显式声明 shared`() = runTest {
        val schemas = schemasByName()
        for (tool in listOf("list_plans", "get_settings", "get_schedule", "get_history", "suggest_user_setting")) {
            assertEquals("shared", visibilityOf(schemas, tool), "$tool 应显式 shared（宿主聚合面可见）")
        }
    }

    @Test
    fun `写工具缺省不声明=default-deny PRIVATE`() = runTest {
        val schemas = schemasByName()
        for (tool in listOf("add_plan", "update_plan", "update_settings", "update_fixed_slots",
                            "propose_schedule", "adjust_blocks", "upsert_background", "merge_backgrounds", "upsert_facts")) {
            assertNull(visibilityOf(schemas, tool), "$tool 写工具不应声明 shared（AI 写权限不暴露局域网 PC）")
        }
    }

    @Test
    fun `15 工具全数在场且声明只增不改原字段`() = runTest {
        val schemas = schemasByName()
        assertEquals(15, schemas.size, "工具总数应恒 15（声明注入不得增删工具）")
        val listPlans = schemas["list_plans"]!!
        assertEquals("object", listPlans["inputSchema"]!!.jsonObject["type"]!!.jsonPrimitive.content,
            "原字段应原样保留（注入只加 _meta 键）")
    }
}
