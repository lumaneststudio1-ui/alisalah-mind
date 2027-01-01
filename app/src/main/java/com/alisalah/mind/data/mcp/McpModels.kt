package com.alisalah.mind.data.mcp

import com.alisalah.mind.data.local.KeystoreCipher
import org.json.JSONArray
import org.json.JSONObject

data class McpServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val authToken: String = "",
    val enabled: Boolean = true,
    val cachedTools: List<McpToolInfo> = emptyList()
)

data class McpToolInfo(
    val serverId: String,
    val serverName: String,
    val rawName: String,
    val geminiName: String,
    val description: String,
    val inputSchemaJson: String
)

object McpJsonCodec {

    fun sanitizeToolName(serverKey: String, rawToolName: String): String {
        val s = serverKey.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(16).ifBlank { "srv" }
        val t = rawToolName.lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').take(36).ifBlank { "tool" }
        return "mcp_${s}_$t".take(60)
    }

    fun serialize(servers: List<McpServerConfig>, encryptToken: (String) -> String = { KeystoreCipher.encrypt(it) }): String {
        val arr = JSONArray()
        for (srv in servers) {
            val toolsArr = JSONArray()
            for (t in srv.cachedTools) {
                toolsArr.put(
                    JSONObject().apply {
                        put("rawName", t.rawName)
                        put("geminiName", t.geminiName)
                        put("description", t.description)
                        put("inputSchemaJson", t.inputSchemaJson)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", srv.id)
                    put("name", srv.name)
                    put("url", srv.url)
                    put("authTokenEnc", if (srv.authToken.isBlank()) "" else encryptToken(srv.authToken))
                    put("enabled", srv.enabled)
                    put("tools", toolsArr)
                }
            )
        }
        return arr.toString()
    }

    fun deserialize(rawJson: String, decryptToken: (String) -> String = { KeystoreCipher.decrypt(it) }): List<McpServerConfig> {
        if (rawJson.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").ifBlank { continue }
                val name = obj.optString("name", "MCP").ifBlank { "MCP" }
                val url = obj.optString("url", "").trim().ifBlank { continue }
                val enc = obj.optString("authTokenEnc", "")
                val token = if (enc.isBlank()) "" else runCatching { decryptToken(enc) }.getOrDefault("")
                val enabled = obj.optBoolean("enabled", true)
                val toolsArr = obj.optJSONArray("tools")
                val tools = buildList {
                    if (toolsArr != null) {
                        for (j in 0 until toolsArr.length()) {
                            val t = toolsArr.optJSONObject(j) ?: continue
                            val rawName = t.optString("rawName", "").ifBlank { continue }
                            val gemName = t.optString("geminiName", "").ifBlank { sanitizeToolName(id, rawName) }
                            add(
                                McpToolInfo(
                                    serverId = id,
                                    serverName = name,
                                    rawName = rawName,
                                    geminiName = gemName,
                                    description = t.optString("description", "MCP tool"),
                                    inputSchemaJson = t.optString("inputSchemaJson", """{"type":"object"}""")
                                )
                            )
                        }
                    }
                }
                add(McpServerConfig(id, name, url, token, enabled, tools))
            }
        }
    }
}
