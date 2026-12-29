package app.shiguang.shiguang.service

import app.shiguang.core.mcp.McpServer
import app.shiguang.core.mcp.McpToolFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket

/**
 * 回环 HTTP 传输层对拍（N8c，mcp_settings.md §C 转正清单；内核=McpServer 真件）：
 * 顺序闸（origin→token→path→method）+ POST 200 / 通知 202 / 坏 JSON -32700 /
 * ping 命令面。错误串逐字（Dart http_transport.dart 镜像）。
 */
class HttpTransportTest {

    private val toolFace = object : McpToolFace {
        override fun schemas(): List<JsonObject> = emptyList()
        override suspend fun call(name: String, args: JsonObject): JsonElement = JsonPrimitive("ok:$name")
    }

    private fun newServer(token: String?): Pair<HttpTransport, Int> {
        val server = McpServer(toolFace)
        val transport = HttpTransport(server, tokenProvider = { token })
        val scope = CoroutineScope(Dispatchers.IO)
        transport.start(scope, port = 0) // 临时端口
        return transport to transport.port
    }

    /** 极简 HTTP 客户端（单请求会话，Connection: close 同形）。 */
    private fun http(
        port: Int,
        method: String,
        path: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Triple<Int, Map<String, String>, String> {
        val socket = Socket("127.0.0.1", port)
        socket.use { s ->
            val writer = OutputStreamWriter(s.outputStream, Charsets.UTF_8)
            writer.write("$method $path HTTP/1.1\r\n")
            writer.write("Host: 127.0.0.1\r\n")
            headers.forEach { (k, v) -> writer.write("$k: $v\r\n") }
            if (body != null) writer.write("Content-Length: ${body.toByteArray().size}\r\n")
            writer.write("Connection: close\r\n\r\n")
            if (body != null) writer.write(body)
            writer.flush()
            val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
            val status = reader.readLine()!!.split(" ")[1].toInt()
            val respHeaders = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) respHeaders[line.take(idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val len = respHeaders["content-length"]?.toInt() ?: 0
            val buf = CharArray(len)
            var read = 0
            while (read < len) {
                val n = reader.read(buf, read, len - read)
                if (n == -1) break
                read += n
            }
            return Triple(status, respHeaders, String(buf, 0, read))
        }
    }

    @Test
    fun postMcpAnswersAndPingDispatches() {
        val (transport, port) = newServer(token = null)
        try {
            val (status, headers, body) = http(
                port, "POST", "/mcp",
                body = """{"jsonrpc":"2.0","id":1,"method":"ping"}""",
            )
            assertEquals(200, status)
            assertTrue(headers["content-type"]!!.startsWith("application/json"))
            val obj = Json.parseToJsonElement(body).jsonObject
            assertEquals(1, (obj["id"] as? JsonPrimitive)?.content?.toInt())
        } finally {
            transport.stop()
        }
    }

    @Test
    fun notificationAnswers202() {
        val (transport, port) = newServer(token = null)
        try {
            // id 缺席=通知 → 202 无体
            val (status, _, body) = http(
                port, "POST", "/mcp",
                body = """{"jsonrpc":"2.0","method":"ping"}""",
            )
            assertEquals(202, status)
            assertEquals("", body)
        } finally {
            transport.stop()
        }
    }

    @Test
    fun tokenGateReturns401Verbatim() {
        val (transport, port) = newServer(token = "abc123")
        try {
            val (status, _, body) = http(port, "POST", "/mcp", body = "{}")
            assertEquals(401, status)
            assertTrue(body.contains("-32001"))
            assertTrue(body.contains("X-Api-Key 校验失败"))
            // 带对 token → 200（坏 JSON 体回 -32700 但 HTTP 仍 200）
            val (status2, _, body2) = http(
                port, "POST", "/mcp", body = "{\"id\":1,",
                headers = mapOf("x-api-key" to "abc123"),
            )
            assertEquals(200, status2)
            assertTrue("body2=$body2", body2.contains("-32700"))
        } finally {
            transport.stop()
        }
    }

    @Test
    fun foreignOriginRejected403() {
        val (transport, port) = newServer(token = null)
        try {
            val (status, _, body) = http(
                port, "POST", "/mcp", body = "{}",
                headers = mapOf("Origin" to "http://evil.example.com"),
            )
            assertEquals(403, status)
            assertTrue(body.contains("Origin 不被允许"))
            // 本机 origin 放行（localhost 任意端口）
            val (status2, _, _) = http(
                port, "POST", "/mcp", body = """{"jsonrpc":"2.0","id":2,"method":"ping"}""",
                headers = mapOf("Origin" to "http://localhost:3000"),
            )
            assertEquals(200, status2)
        } finally {
            transport.stop()
        }
    }

    @Test
    fun unknownPathAndMethodRejected() {
        val (transport, port) = newServer(token = null)
        try {
            val (status1, _, body1) = http(port, "POST", "/other", body = "{}")
            assertEquals(404, status1)
            assertTrue(body1.contains("未知路径"))
            val (status2, _, body2) = http(port, "GET", "/mcp")
            assertEquals(405, status2)
            assertTrue(body2.contains("仅支持 POST"))
        } finally {
            transport.stop()
        }
    }

    @Test
    fun toolsCallRoundTripThroughKernel() {
        val (transport, port) = newServer(token = null)
        try {
            val (status, _, body) = http(
                port, "POST", "/mcp",
                body = """{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"get_schedule","arguments":{}}}""",
            )
            assertEquals(200, status)
            val result = Json.parseToJsonElement(body).jsonObject["result"]?.jsonObject
            assertEquals("ok:get_schedule", ((result?.get("content")) as? JsonPrimitive)?.content)
        } finally {
            transport.stop()
        }
    }

    @Test
    fun multiByteUtf8BodyRoundTrips() {
        // 回归钉子（2026-12-30 模拟器实测）：readBody 旧实现按字符数读 Content-Length
        // （字节数）——多字节 UTF-8 体（中文）读到流尾仍欠字符 → 挂到 SO_TIMEOUT 掐断，
        // 凡中文体的 MCP 写全灭。钉子=多字节体请求必须 200 往返。
        val (transport, port) = newServer(token = null)
        try {
            val (status, _, body) = http(
                port, "POST", "/mcp",
                body = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"add_plan","arguments":{"title":"复考 P2","spec":"先打开教材第 45 页做例题 🎯"}}}""",
            )
            assertEquals(200, status)
            val result = Json.parseToJsonElement(body).jsonObject["result"]?.jsonObject
            assertEquals("ok:add_plan", ((result?.get("content")) as? JsonPrimitive)?.content)
        } finally {
            transport.stop()
        }
    }

    @Test
    fun startStopRebindsEphemeral() {
        val (transport, port) = newServer(token = null)
        try {
            assertTrue(transport.running)
            assertTrue(port > 0)
        } finally {
            transport.stop()
        }
        assertTrue(!transport.running)
        assertEquals(0, transport.port)
    }

    @Test
    fun runningGuardsDoubleStart() {
        val (transport, port) = newServer(token = null)
        try {
            val scope = CoroutineScope(Dispatchers.IO)
            transport.start(scope, port = port) // 已运行=no-op
            assertEquals(port, transport.port)
        } finally {
            transport.stop()
        }
    }

    // ---- A7 回归钉（audit-hardening P0）：回环面三道限额 ------------------------
    // 127.0.0.1 是设备级回环（同机任意 App 免权限可达），传输层必须自设限额。

    /** A7 专用：自拼请求（截断体/半关写端/客户端读超时可控）。返回 (status, headers, body)。 */
    private fun rawExchange(
        port: Int,
        requestLines: List<String>,
        body: String? = null,
        halfClose: Boolean = false,
        clientSoTimeoutMs: Int = 5000,
    ): Triple<Int?, Map<String, String>, String?> {
        java.net.Socket("127.0.0.1", port).use { s ->
            s.soTimeout = clientSoTimeoutMs
            val writer = OutputStreamWriter(s.outputStream, Charsets.UTF_8)
            requestLines.forEach { writer.write("$it\r\n") }
            if (body != null) writer.write(body)
            writer.flush()
            if (halfClose) s.shutdownOutput()
            return try {
                val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                val statusLine = reader.readLine() ?: return Triple(null, emptyMap<String, String>(), null)
                val status = statusLine.split(" ")[1].toInt()
                val respHeaders = mutableMapOf<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) respHeaders[line.take(idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
                val len = respHeaders["content-length"]?.toInt() ?: 0
                val buf = CharArray(len)
                var read = 0
                while (read < len) {
                    val n = reader.read(buf, read, len - read)
                    if (n == -1) break
                    read += n
                }
                Triple(status, respHeaders, String(buf, 0, read))
            } catch (e: java.net.SocketTimeoutException) {
                Triple(-1, emptyMap<String, String>(), "CLIENT_TIMEOUT")
            } catch (e: java.io.IOException) {
                Triple(-2, emptyMap<String, String>(), "IO_RESET")
            }
        }
    }

    @Test
    fun contentLengthOverLimitRejectedWith413() {
        val (transport, port) = newServer(token = null)
        try {
            // 声明超大 Content-Length 但不发体：修复前 readBody 按声明值无界分配
            // CharArray（OOM 面）；修复后头部结束后、读体前先查上限回 413 不分配。
            val (status, _, _) = rawExchange(
                port,
                listOf(
                    "POST /mcp HTTP/1.1",
                    "Host: 127.0.0.1",
                    "Content-Length: 1000001",
                    "Connection: close",
                    "", // 空行终止头部——超限检查位于头部解析后、读体前
                ),
                halfClose = true,
            )
            assertEquals(413, status)
        } finally {
            transport.stop()
        }
    }

    @Test
    fun headerCountOverLimitRejectedWith431() {
        val (transport, port) = newServer(token = null)
        try {
            // 103 个头（请求行+Host+101 pad）超 100 上限 → 431；修复前无条数上限，
            // 缺 Content-Length 走 400 路径。
            val lines = mutableListOf("POST /mcp HTTP/1.1", "Host: 127.0.0.1")
            repeat(101) { lines.add("X-Pad-$it: pad") }
            val (status, _, _) = rawExchange(port, lines, body = null, halfClose = true)
            assertEquals(431, status)
        } finally {
            transport.stop()
        }
    }

    @Test
    fun slowConnectionClosedBySoTimeout() {
        // 修复前：无 soTimeout——只发请求行即停的连接永久占住 IO 线程；客户端 3s 读
        // 超时=服务端从未关闭 → 红。修复后：服务端读超时到点断开 → 客户端 EOF → 绿。
        val server = McpServer(toolFace)
        val transport = HttpTransport(server, tokenProvider = { null }, soTimeoutMs = 300)
        val scope = CoroutineScope(Dispatchers.IO)
        transport.start(scope, port = 0)
        try {
            java.net.Socket("127.0.0.1", transport.port).use { s ->
                s.soTimeout = 3000
                val writer = OutputStreamWriter(s.outputStream, Charsets.UTF_8)
                writer.write("POST /mcp HTTP/1.1\r\n") // 只发请求行即停——慢速连接
                writer.flush()
                val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                val outcome = try {
                    reader.readLine() // 修复后：EOF（服务端关连接）→ null
                } catch (e: java.net.SocketTimeoutException) {
                    "CLIENT_TIMEOUT" // 服务端未关连接（修复前行为）
                } catch (e: java.io.IOException) {
                    null // 连接被服务端断开（reset）同视为已关
                }
                assertTrue("慢速连接应被 soTimeout 关闭而非永久占住处理线程", outcome != "CLIENT_TIMEOUT")
            }
        } finally {
            transport.stop()
        }
    }
}
