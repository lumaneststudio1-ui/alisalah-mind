package com.alisalah.mind.data.agent

import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.GeminiResponseParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

object DeepResearchClient {

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val API_REVISION = "2026-05-20"
    const val DEFAULT_AGENT = "deep-research-preview-04-2026"

    suspend fun runBackgroundResearch(
        apiKey: String,
        topic: String,
        cancelled: AtomicBoolean,
        onStatus: (String) -> Unit
    ): AiOutcome<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("أضف مفتاح Gemini API أولاً لتشغيل البحث المعمّق.")
        }
        val cleanTopic = topic.trim()
        if (cleanTopic.length < 4) {
            return@withContext AiOutcome.Error("اكتب موضوع البحث بوضوح.")
        }

        onStatus("بدء البحث المعمّق في الخلفية...")
        val payload = JSONObject()
            .put("agent", DEFAULT_AGENT)
            .put("input", "اكتب تقريراً بحثياً دقيقاً ومنظماً باللغة العربية مع خلاصة تنفيذية ومراجع موثقة حول: $cleanTopic")
            .put("background", true)

        val startRes = httpJson("POST", ENDPOINT, apiKey, payload, readTimeoutMs = 30_000)
        val startBody = when (startRes) {
            is AiOutcome.Error -> return@withContext startRes
            is AiOutcome.Success -> startRes.value
        }
        val interactionId = runCatching { JSONObject(startBody).optString("id", "") }.getOrDefault("")
        if (interactionId.isBlank()) {
            return@withContext AiOutcome.Error("لم يرجع معرّف مهمة البحث المعمّق.")
        }

        val maxPolls = 80 // ~10.6 minutes max at 8s interval
        for (i in 1..maxPolls) {
            if (cancelled.get()) {
                return@withContext AiOutcome.Error("تم إلغاء البحث المعمّق.")
            }
            onStatus("يبحث ويجمع المصادر ($i)...")
            delay(8_000L)
            if (cancelled.get()) {
                return@withContext AiOutcome.Error("تم إلغاء البحث المعمّق.")
            }
            val pollRes = httpJson("GET", "$ENDPOINT/$interactionId", apiKey, body = null, readTimeoutMs = 25_000)
            if (pollRes is AiOutcome.Error) continue
            val body = (pollRes as AiOutcome.Success).value
            val obj = runCatching { JSONObject(body) }.getOrNull() ?: continue
            when (obj.optString("status", "")) {
                "completed" -> {
                    val report = GeminiResponseParser.extractOutputText(body)
                        ?: return@withContext AiOutcome.Error("انتهى البحث لكن لم يُرجع نص التقرير.")
                    return@withContext AiOutcome.Success(report)
                }
                "failed", "cancelled" -> {
                    val err = obj.optJSONArray("errors")?.toString()?.take(200)
                        ?: obj.optString("error", "فشل البحث المعمّق")
                    return@withContext AiOutcome.Error("فشل البحث المعمّق: $err")
                }
            }
        }
        AiOutcome.Error("تجاوز البحث المعمّق الوقت المحدد — جرّب موضوعاً أضيق.")
    }

    private fun httpJson(
        method: String,
        urlStr: String,
        apiKey: String,
        body: JSONObject?,
        readTimeoutMs: Int
    ): AiOutcome<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 12_000
                readTimeout = readTimeoutMs
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Api-Revision", API_REVISION)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code in 200..299) AiOutcome.Success(text)
            else AiOutcome.Error(GeminiResponseParser.mapHttpErrorAr("Deep Research", code, text))
        } catch (e: Exception) {
            AiOutcome.Error("تعذر الاتصال بـ Deep Research: ${e.message ?: "تحقق من الإنترنت"}")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
