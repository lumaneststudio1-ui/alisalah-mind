package com.alisalah.mind.data.mcp

import com.alisalah.mind.data.ai.AiOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object McpClient {

    private val rpcId = AtomicInteger(1)
    private val sessionIds = ConcurrentHashMap<String, String>()

    /**
     * Parses a JSON-RPC response body whether returned as plain JSON or Streamable HTTP SSE (`data: {...}`).
     */
    fun parseJsonRpcPayload(rawBody: String, contentType: String?): JSONObject? {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return null
        val isSse = contentType?.lowercase()?.contains("text/event-stream") == true ||
            trimmed.startsWith("event:") || trimmed.startsWith("data:")
        if (!isSse) {
            return runCatching { JSONObject(trimmed) }.getOrNull()
        }
        var lastResult: JSONObject? = null
        for (line in trimmed.lineSequence()) {
            val l = line.trim()
            if (l.startsWith("data:")) {
                val data = l.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val obj = runCatching { JSONObject(data) }.getOrNull() ?: continue
                if (obj.has("result") || obj.has("error")) lastResult = obj
            }
        }
        return lastResult
    }

    suspend fun discoverTools(server: McpServerConfig): AiOutcome<List<McpToolInfo>> =
        withContext(Dispatchers.IO) {
            // 1) Initialize MCP session (gracefully continue if server is stateless)
            val initParams = JSONObject().apply {
                put("protocolVersion", "2025-03-26")
                put("capabilities", JSONObject())
                put(
                    "clientInfo",
                    JSONObject().put("name", "AliSalahMind").put("version", "5.0.0")
                )
            }
            sendRpc(server, "initialize", initParams, readTimeoutMs = 15_000)

            // 2) List available tools
            when (val res = sendRpc(server, "tools/list", JSONObject(), readTimeoutMs = 20_000)) {
                is AiOutcome.Error -> res
                is AiOutcome.Success -> {
                    val resultObj = res.value.optJSONObject("result")
                        ?: return@withContext AiOutcome.Error("استجابة MCP غير صالحة من ${server.name}")
                    val toolsArr = resultObj.optJSONArray("tools") ?: JSONArray()
                    val tools = buildList {
                        for (i in 0 until toolsArr.length()) {
                            val t = toolsArr.optJSONObject(i) ?: continue
                            val rawName = t.optString("name", "").trim()
                            if (rawName.isEmpty()) continue
                            val desc = t.optString("description", "أداة من خادم ${server.name}").take(320)
                            val schema = t.optJSONObject("inputSchema")?.toString() ?: """{"type":"object"}"""
                            add(
                                McpToolInfo(
                                    serverId = server.id,
                                    serverName = server.name,
                                    rawName = rawName,
                                    geminiName = McpJsonCodec.sanitizeToolName(server.id, rawName),
                                    description = "[${server.name}] $desc",
                                    inputSchemaJson = schema
                                )
                            )
                        }
                    }
                    AiOutcome.Success(tools)
                }
            }
        }

    suspend fun callTool(
        server: McpServerConfig,
        rawToolName: String,
        arguments: JSONObject
    ): AiOutcome<String> = withContext(Dispatchers.IO) {
        if (!sessionIds.containsKey(server.id)) {
            val initParams = JSONObject().apply {
                put("protocolVersion", "2025-03-26")
                put("capabilities", JSONObject())
                put("clientInfo", JSONObject().put("name", "AliSalahMind").put("version", "5.0.0"))
            }
            sendRpc(server, "initialize", initParams, readTimeoutMs = 12_000)
        }
        val params = JSONObject().apply {
            put("name", rawToolName)
            put("arguments", arguments)
        }
        when (val res = sendRpc(server, "tools/call", params, readTimeoutMs = 35_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val errObj = res.value.optJSONObject("error")
                if (errObj != null) {
                    return@withContext AiOutcome.Error(errObj.optString("message", "خطأ في أداة MCP"))
                }
                val result = res.value.optJSONObject("result")
                val contentArr = result?.optJSONArray("content")
                if (contentArr != null && contentArr.length() > 0) {
                    val sb = StringBuilder()
                    for (i in 0 until contentArr.length()) {
                        val item = contentArr.optJSONObject(i) ?: continue
                        val text = item.optString("text", "")
                        if (text.isNotEmpty()) {
                            if (sb.isNotEmpty()) sb.append("\n")
                            sb.append(text)
                        }
                    }
                    val out = sb.toString().ifBlank { result.toString() }
                    AiOutcome.Success(out.take(8_000))
                } else {
                    AiOutcome.Success((result?.toString() ?: "تم").take(8_000))
                }
            }
        }
    }

    private fun sendRpc(
        server: McpServerConfig,
        method: String,
        params: JSONObject,
        readTimeoutMs: Int
    ): AiOutcome<JSONObject> {
        val urlStr = server.url.trim()
        if (!urlStr.startsWith("http://") && !urlStr.startsWith("https://")) {
            return AiOutcome.Error("رابط خادم MCP يجب أن يبدأ بـ https:// أو http://")
        }
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", rpcId.getAndIncrement())
            put("method", method)
            put("params", params)
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json, text/event-stream")
                if (server.authToken.isNotBlank()) {
                    val bearer = if (server.authToken.startsWith("Bearer ", ignoreCase = true)) {
                        server.authToken.trim()
                    } else "Bearer ${server.authToken.trim()}"
                    setRequestProperty("Authorization", bearer)
                }
                sessionIds[server.id]?.let { sid ->
                    setRequestProperty("Mcp-Session-Id", sid)
                }
            }
            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            conn.getHeaderField("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sid ->
                sessionIds[server.id] = sid
            }
            val code = conn.responseCode
            val contentType = conn.contentType
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                return AiOutcome.Error("خطأ اتصال بخادم ${server.name} ($code): ${body.take(180)}")
            }
            val parsed = parseJsonRpcPayload(body, contentType)
                ?: return AiOutcome.Error("استجابة غير مفهومة من ${server.name}")
            if (parsed.has("error") && method != "initialize") {
                val msg = parsed.optJSONObject("error")?.optString("message") ?: "خطأ MCP"
                return AiOutcome.Error(msg)
            }
            AiOutcome.Success(parsed)
        } catch (e: Exception) {
            AiOutcome.Error("تعذر الاتصال بخادم ${server.name}: ${e.message ?: "تحقق من الرابط"}")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
