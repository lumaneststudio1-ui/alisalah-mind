package com.alisalah.mind.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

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
            val messages = buildMessages(request)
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

    override suspend fun streamAnswer(
        request: AiAnswerRequest,
        onDelta: (String) -> Unit
    ): AiOutcome<String> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext AiOutcome.Error("رابط Base URL غير مضاف")
        val payload = JSONObject().apply {
            put("model", modelName)
            put("messages", buildMessages(request))
            put("stream", true)
        }
        var conn: HttpURLConnection? = null
        val full = StringBuilder()
        try {
            conn = (URL(chatUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 75_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "text/event-stream")
                if (apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                }
            }
            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                return@withContext AiOutcome.Error(GeminiResponseParser.mapHttpErrorAr(displayNameAr, code, errText))
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val delta = GeminiResponseParser.extractOpenAiSseDelta(data)
                    if (delta != null) {
                        full.append(delta)
                        onDelta(delta)
                    }
                }
            }
            if (full.isNotBlank()) AiOutcome.Success(full.toString().trim())
            else generateAnswer(request)
        } catch (ce: CancellationException) {
            if (full.isNotBlank()) AiOutcome.Success(full.toString().trim())
            else throw ce
        } catch (e: Exception) {
            if (full.isNotBlank()) AiOutcome.Success(full.toString().trim())
            else AiOutcome.Error("تعذر الاتصال بالمزوّد: ${e.message ?: "تحقق من الرابط والإنترنت"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun buildMessages(request: AiAnswerRequest): JSONArray = JSONArray().apply {
        if (request.systemInstruction.isNotBlank()) {
            put(JSONObject().put("role", "system").put("content", request.systemInstruction))
        }
        val images = request.attachments.filter { it.kind == AttachmentKind.IMAGE && it.bytes != null }
        val textDocs = request.attachments.filter { it.kind == AttachmentKind.TEXT_DOC && !it.extractedText.isNullOrBlank() }
        val fullText = buildString {
            if (textDocs.isNotEmpty()) {
                append("=== ملفات مرفقة في هذه الرسالة ===\n")
                textDocs.forEach { doc ->
                    append("الملف: ${doc.displayName}\n")
                    append(doc.extractedText!!.take(20_000))
                    append("\n---\n")
                }
                append("\n")
            }
            append(request.userPrompt)
        }
        if (images.isEmpty()) {
            put(JSONObject().put("role", "user").put("content", fullText))
        } else {
            val parts = JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", fullText))
                images.forEach { img ->
                    val b64 = android.util.Base64.encodeToString(img.bytes, android.util.Base64.NO_WRAP)
                    val mime = img.mimeType.ifBlank { "image/jpeg" }
                    put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64"))
                    )
                }
            }
            put(JSONObject().put("role", "user").put("content", parts))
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
