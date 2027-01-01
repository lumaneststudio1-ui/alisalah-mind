package com.alisalah.mind.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Supports any OpenAI-compatible /chat/completions endpoint:
 * OpenRouter, OpenAI, Groq, DeepSeek, Ollama, LM Studio, or self-hosted servers.
 */
class OpenAiCompatibleProvider(
    private val baseUrl: String,
    private val apiKey: String,
    override val modelName: String
) : AiProvider {

    override val providerId: String = "openai_compat"
    override val displayNameAr: String = "مزوّد متوافق مع OpenAI"

    private val chatUrl: String
        get() {
            val clean = baseUrl.trim().trimEnd('/')
            return if (clean.endsWith("/chat/completions")) clean else "$clean/chat/completions"
        }

    override suspend fun testConnection(): AiOutcome<String> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext AiOutcome.Error("أدخل رابط Base URL أولاً")
        val messages = JSONArray().put(
            JSONObject().put("role", "user").put("content", "Reply with OK only.")
        )
        val payload = JSONObject().apply {
            put("model", modelName)
            put("messages", messages)
            put("max_tokens", 16)
        }
        when (val res = postChat(payload, readTimeoutMs = 25_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val out = GeminiResponseParser.extractOpenAiText(res.value)
                if (out != null) AiOutcome.Success("تم الاتصال بنجاح عبر $modelName ✓")
                else AiOutcome.Error("تم الاتصال لكن لم يُعثر على نص في الاستجابة")
            }
        }
    }

    override suspend fun generateAnswer(request: AiAnswerRequest): AiOutcome<String> =
        withContext(Dispatchers.IO) {
            if (baseUrl.isBlank()) return@withContext AiOutcome.Error("رابط Base URL غير مضاف")
            val messages = JSONArray()
            if (request.systemInstruction.isNotBlank()) {
                messages.put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", request.systemInstruction)
                )
            }
            messages.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", request.userPrompt)
            )
            val payload = JSONObject().apply {
                put("model", modelName)
                put("messages", messages)
            }
            when (val res = postChat(payload, readTimeoutMs = 65_000)) {
                is AiOutcome.Error -> res
                is AiOutcome.Success -> {
                    val out = GeminiResponseParser.extractOpenAiText(res.value)
                    if (out != null) AiOutcome.Success(out)
                    else AiOutcome.Error("لم يرجع المزوّد نصاً في الإجابة")
                }
            }
        }

    override suspend fun extractFromImage(
        bytes: ByteArray,
        mimeType: String,
        hint: String?
    ): AiOutcome<ExtractionResult> =
        AiOutcome.Error("استخراج الصور مباشرةً مدعوم حالياً عبر Gemini API — فعّل Gemini أو أضف مفتاحه.")

    override suspend fun extractFromPdf(
        bytes: ByteArray,
        fileName: String
    ): AiOutcome<ExtractionResult> =
        AiOutcome.Error("استخراج PDF بالذكاء الاصطناعي مدعوم حالياً عبر Gemini API — فعّل Gemini أو أضف مفتاحه.")

    override suspend fun transcribeAudio(
        bytes: ByteArray,
        mimeType: String,
        fileName: String
    ): AiOutcome<ExtractionResult> =
        AiOutcome.Error("تفريغ الصوت مدعوم حالياً عبر Gemini API — فعّل Gemini أو أضف مفتاحه.")

    private fun postChat(body: JSONObject, readTimeoutMs: Int): AiOutcome<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(chatUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                if (apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                }
            }
            conn.outputStream.use { out ->
                out.write(body.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code in 200..299) {
                AiOutcome.Success(text)
            } else {
                AiOutcome.Error(GeminiResponseParser.mapHttpErrorAr(displayNameAr, code, text))
            }
        } catch (e: Exception) {
            AiOutcome.Error("تعذر الاتصال بالمزوّد: ${e.message ?: "تحقق من الرابط والإنترنت"}")
        } finally {
            conn?.disconnect()
        }
    }
}
