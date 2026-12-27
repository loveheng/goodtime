package app.shiguang.shiguang

import app.shiguang.core.mcp.McpRpcError
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A6 回归钉（audit-hardening P0）：Binder per-call 5s 预算（thirdconnect.md §1.2.2）
 * 必须真实存在——超预算 -32000、领域拒绝原码透传、意外异常 -32603、快调用透传。
 * 修复前形态：Service 双路径 runBlocking 无超时，挂起调用（如天气网络卡死）可无限
 * 占死 Binder 线程；F1 worker 卡死则后续 tools/call 永远只收占位帧、终帧永不推。
 */
class BinderCallBudgetTest {

    @Test
    fun `慢调用超预算回 -32000 且到点即断`() = runBlocking {
        val start = System.nanoTime()
        val frame = BinderCallBudget.dispatch(
            """{"jsonrpc":"2.0","id":7,"method":"tools/call"}""",
            call = { _ -> delay(400); "ok-frame" },
            budgetMs = 50,
        )
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        // 无超时时慢调用原帧透传（非 JSON）——runCatching 防解析崩替代干净断言
        val error = runCatching { Json.parseToJsonElement(frame).jsonObject["error"]?.jsonObject }.getOrNull()
        assertEquals(-32000, error?.get("code")?.jsonPrimitive?.content?.toInt())
        assertTrue("应在预算到点即断（elapsed=${elapsedMs}ms）", elapsedMs < 300)
    }

    @Test
    fun `领域拒绝原码透传`() = runBlocking {
        val frame = BinderCallBudget.dispatch(
            """{"jsonrpc":"2.0","id":8,"method":"tools/call"}""",
            call = { _ -> throw McpRpcError("参数不合法", -32602) },
            budgetMs = 5_000,
        )
        assertTrue("frame=$frame", frame.contains("-32602") && frame.contains("参数不合法"))
    }

    @Test
    fun `意外异常兜底 -32603`() = runBlocking {
        val frame = BinderCallBudget.dispatch(
            """{"jsonrpc":"2.0","id":9}""",
            call = { _ -> throw IllegalStateException("内核炸了") },
            budgetMs = 5_000,
        )
        assertTrue("frame=$frame", frame.contains("-32603"))
    }

    @Test
    fun `快调用原样透传`() = runBlocking {
        val frame = BinderCallBudget.dispatch(
            """{"jsonrpc":"2.0","id":1,"method":"ping"}""",
            call = { _ -> """{"jsonrpc":"2.0","id":1,"result":"pong"}""" },
            budgetMs = 5_000,
        )
        assertTrue("frame=$frame", frame.contains("pong"))
    }
}
