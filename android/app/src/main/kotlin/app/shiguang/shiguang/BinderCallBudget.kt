package app.shiguang.shiguang

import app.shiguang.core.mcp.McpRpcError
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Binder per-call 预算单元（thirdconnect.md §1.2.2 红线；audit-hardening A6 自
 * ShiguangMcpBinderService 双路径抽取可测）：超预算 -32000（防宿主 _pendingTerminal
 * 悬挂 / F1 终帧永不推）、领域拒绝原码透传、其余异常 -32603 兜底。
 *
 * 错误帧用 kotlinx 构造——org.json 在 JVM 单测桩化（returnDefaultValues）下不可用，
 * A6 红测实证；键序/紧凑度与原 org.json 输出逐字一致。
 */
internal object BinderCallBudget {

    const val BUDGET_MS = 5_000L

    /**
     * 同步/F1 双路径共用的调度预算。[call] 为内核挂起调用；[budgetMs] 测试可注入，
     * 生产固定 [BUDGET_MS]。
     */
    suspend fun dispatch(
        request: String,
        call: suspend (String) -> String,
        budgetMs: Long = BUDGET_MS,
    ): String =
        try {
            withTimeout(budgetMs) { call(request) }
        } catch (e: TimeoutCancellationException) {
            errorJson(request, -32000, "MCP 调用超预算（>$budgetMs ms）")
        } catch (e: McpRpcError) {
            errorJson(request, e.code, e.message)
        } catch (e: Exception) {
            errorJson(request, -32603, "MCP Binder 调用失败: ${e.message}")
        }

    /** 错误帧构造（id 原样回填请求侧；键序 jsonrpc→id→error 与原 org.json 一致）。 */
    fun errorJson(request: String, code: Int, message: String): String {
        val idElement: kotlinx.serialization.json.JsonElement = try {
            (Json.parseToJsonElement(request) as? JsonObject)?.get("id") ?: JsonNull
        } catch (_: Exception) {
            JsonNull
        }
        return buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", idElement)
            put("error", buildJsonObject {
                put("code", code)
                put("message", message)
            })
        }.toString()
    }
}
