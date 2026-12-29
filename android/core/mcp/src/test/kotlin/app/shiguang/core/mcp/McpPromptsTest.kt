package app.shiguang.core.mcp

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * m1 MCP prompts 实装测试（设计稿 §7 行为层第二层）：
 * prompts/list 六 SOP 元数据 + prompts/get 内容直供（与类路径资源逐字同源）+
 * promptFace 缺席 legacy 行为（initialize capabilities 无 prompts 键、prompts/get -32601）。
 * 内容单源验证：get 返回体 text 与 docs/playbook 源文件（经 Gradle 同步面）逐字一致。
 */
class McpPromptsTest {

    private val stubFace = object : McpToolFace {
        override fun schemas(): List<JsonObject> = emptyList()
        override suspend fun call(name: String, args: JsonObject) = JsonArray(emptyList())
    }

    private val server = McpServer(toolFace = stubFace, promptFace = NativePromptFace())
    private val legacyServer = McpServer(toolFace = stubFace)

    private suspend fun request(srv: McpServer, method: String, params: JsonObject? = null): JsonObject {
        val raw = if (params != null) {
            """{"jsonrpc":"2.0","id":1,"method":"$method","params":${Json.encodeToString(JsonObject.serializer(), params)}}"""
        } else {
            """{"jsonrpc":"2.0","id":1,"method":"$method"}"""
        }
        return Json.parseToJsonElement(srv.handleJsonRpc(raw)).jsonObject["result"]!!.jsonObject
    }

    private suspend fun errorFrame(srv: McpServer, raw: String): JsonObject =
        Json.parseToJsonElement(srv.handleJsonRpc(raw)).jsonObject["error"]!!.jsonObject

    @Test
    fun `prompts-list 返回六 SOP 且描述取 H1 单源`() = runTest {
        val result = request(server, "prompts/list")
        val prompts = result["prompts"]!!.jsonArray
        assertEquals(6, prompts.size)
        assertEquals(NativePromptFace.PROMPT_NAMES, prompts.map { it.jsonObject["name"]!!.jsonPrimitive.content })
        val byName = prompts.associate {
            it.jsonObject["name"]!!.jsonPrimitive.content to it.jsonObject["description"]!!.jsonPrimitive.content
        }
        assertEquals("schedule —— 排程流程（playbook）", byName["schedule"])
        assertEquals("clarify —— 澄清流程（playbook）", byName["clarify"])
        assertEquals("facts —— 事实凭证（playbook）", byName["facts"])
    }

    @Test
    fun `prompts-get 内容与 playbook 资源逐字同源`() = runTest {
        val result = request(server, "prompts/get", buildJsonObject { put("name", "schedule") })
        assertEquals("schedule —— 排程流程（playbook）", result["description"]!!.jsonPrimitive.content)
        val messages = result["messages"]!!.jsonArray
        assertEquals(1, messages.size)
        val msg = messages[0].jsonObject
        assertEquals("user", msg["role"]!!.jsonPrimitive.content)
        val content = msg["content"]!!.jsonObject
        assertEquals("text", content["type"]!!.jsonPrimitive.content)
        val text = content["text"]!!.jsonPrimitive.content
        assertTrue(text.contains("# schedule"), "正文含 H1（整份原文直供，含 frontmatter）")
        // 单源验证：与 docs/playbook 源文件（Gradle 同步前原件）逐字一致（§7 不分叉纪律）
        val src = File("../../../docs/playbook/schedule.md").readText()
        assertEquals(src, text, "prompts 内容须与 docs/playbook 同源")
    }

    @Test
    fun `prompts-get 未知 name 拒 -32602`() = runTest {
        val err = errorFrame(server, """{"jsonrpc":"2.0","id":1,"method":"prompts/get","params":{"name":"nope"}}""")
        assertEquals(Err.INVALID_PARAMS, err["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `prompts-get 缺 name 拒 -32602`() = runTest {
        val err = errorFrame(server, """{"jsonrpc":"2.0","id":1,"method":"prompts/get","params":{}}""")
        assertEquals(Err.INVALID_PARAMS, err["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `promptFace 缺席 legacy 行为不变`() = runTest {
        // initialize capabilities 无 prompts 键（P0 向量零波及）
        val init = request(legacyServer, "initialize")
        val caps = init["capabilities"]!!.jsonObject
        assertFalse("prompts" in caps.keys, "无 promptFace 时不得声明 prompts capability")
        // prompts/list 空数组（旧行为）
        val list = request(legacyServer, "prompts/list")
        assertEquals(0, list["prompts"]!!.jsonArray.size)
        // prompts/get → -32601（方法未装配）
        val err = errorFrame(legacyServer, """{"jsonrpc":"2.0","id":1,"method":"prompts/get","params":{"name":"schedule"}}""")
        assertEquals(Err.METHOD_NOT_FOUND, err["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `promptFace 在场 initialize 声明 prompts capability`() = runTest {
        val init = request(server, "initialize")
        val promptsCap = init["capabilities"]!!.jsonObject["prompts"]!!.jsonObject
        assertEquals(false, promptsCap["listChanged"]!!.jsonPrimitive.content.toBooleanStrict())
    }
}
