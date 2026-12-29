package app.shiguang.core.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Prompt 面实现（m1 MCP prompts 实装，schedule-app §7 行为层第二层）：
 * 内容唯一出处 = docs/playbook 下六 SOP 文件（「skill 与 prompts 内容同源不分叉」纪律——
 * Gradle syncPlaybookPrompts 构建期同步入本模块 resources，禁仓内复制副本）。
 *
 * description 取文件 H1（亦单源零分叉）；装载失败属工程装配缺陷，直接抛
 * （[NativeToolFace] tool_schemas 同口径）。v1 无 arguments——playbook SOP 全文直供。
 */
class NativePromptFace : McpPromptFace {

    companion object {
        /**
         * playbook 六 SOP（设计稿 §7 四流程 + dump 十轮 + facts 十八轮勘误扩展；
         * 计数勘误同 §6 工具面口径——按现行 playbook 集合，非旧账「四」）。
         */
        val PROMPT_NAMES = listOf("schedule", "clarify", "decompose", "govern", "dump", "facts")
    }

    private val definitions: List<JsonObject> by lazy {
        PROMPT_NAMES.map { name ->
            buildJsonObject {
                put("name", name)
                put("description", descriptionOf(loadPlaybook(name), name))
            }
        }
    }

    override fun prompts(): List<JsonObject> = definitions

    override suspend fun get(name: String, args: JsonObject): JsonElement {
        if (name !in PROMPT_NAMES) {
            throw McpRpcError("未知 prompt: $name", Err.INVALID_PARAMS)
        }
        val text = loadPlaybook(name)
        return buildJsonObject {
            put("description", descriptionOf(text, name))
            put("messages", JsonArray(listOf(buildJsonObject {
                put("role", "user")
                put("content", buildJsonObject {
                    put("type", "text")
                    put("text", text)
                })
            })))
        }
    }

    private fun loadPlaybook(name: String): String =
        NativePromptFace::class.java.getResourceAsStream("/playbook/$name.md")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("playbook/$name.md 资源缺失（:core:mcp 装配面——查 Gradle syncPlaybookPrompts 同步）")

    /** H1 为 description（单源）；无 H1 回落 name（防御；测试钉六描述）。 */
    private fun descriptionOf(text: String, name: String): String {
        var inFrontmatter = false
        for (line in text.lineSequence()) {
            val t = line.trim()
            if (t == "---") {
                inFrontmatter = !inFrontmatter
                continue
            }
            if (!inFrontmatter && t.startsWith("# ")) return t.removePrefix("# ").trim()
        }
        return name
    }
}
