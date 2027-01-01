package com.alisalah.mind.data.ai

import android.util.Base64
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

data class AgentFunctionCall(
    val id: String,
    val name: String,
    val arguments: JSONObject
)

data class AgentTurnResponse(
    val stepsArray: JSONArray,
    val functionCalls: List<AgentFunctionCall>,
    val outputText: String?,
    val usedGoogleSearch: Boolean
)

class GeminiProvider(
    private val apiKey: String,
    override val modelName: String
) : AiProvider {

    override val providerId: String = "gemini"
    override val displayNameAr: String = "Gemini API"

    override suspend fun testConnection(): AiOutcome<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("أدخل مفتاح Gemini API أولاً")
        }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            put("input", "Reply with OK only.")
        }
        when (val res = postInteraction(payload, readTimeoutMs = 20_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val text = GeminiResponseParser.extractOutputText(res.value)
                if (text != null) {
                    AiOutcome.Success("تم الاتصال بنجاح عبر $modelName ✓")
                } else {
                    AiOutcome.Error("تم الاتصال لكن لم يُعثر على نص في الاستجابة")
                }
            }
        }
    }

    override suspend fun generateAnswer(request: AiAnswerRequest): AiOutcome<String> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) {
                return@withContext AiOutcome.Error("مفتاح Gemini API غير مضاف")
            }
            val payload = JSONObject().apply {
                put("model", modelName)
                put("store", false)
                if (request.systemInstruction.isNotBlank()) {
                    put("system_instruction", request.systemInstruction)
                }
                put("input", buildRequestInput(request))
            }
            when (val res = postInteraction(payload, readTimeoutMs = 60_000)) {
                is AiOutcome.Error -> res
                is AiOutcome.Success -> {
                    val out = GeminiResponseParser.extractOutputText(res.value)
                    if (out != null) AiOutcome.Success(out.trim())
                    else AiOutcome.Error("لم يرجع Gemini نصاً في الإجابة")
                }
            }
        }

    override suspend fun streamAnswer(
        request: AiAnswerRequest,
        onDelta: (String) -> Unit
    ): AiOutcome<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("مفتاح Gemini API غير مضاف")
        }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            put("stream", true)
            if (request.systemInstruction.isNotBlank()) {
                put("system_instruction", request.systemInstruction)
            }
            put("input", buildRequestInput(request))
        }
        var conn: HttpURLConnection? = null
        val full = StringBuilder()
        try {
            conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 75_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Api-Revision", API_REVISION)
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
                var currentEvent: String? = null
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("event:") -> {
                            currentEvent = line.removePrefix("event:").trim()
                        }
                        line.startsWith("data:") -> {
                            val data = line.removePrefix("data:").trim()
                            val delta = GeminiResponseParser.extractGeminiSseDelta(currentEvent, data)
                            if (delta != null) {
                                full.append(delta)
                                onDelta(delta)
                            } else if (currentEvent == "error") {
                                val msg = runCatching {
                                    JSONObject(data).optJSONObject("error")?.optString("message")
                                }.getOrNull()
                                if (full.isEmpty()) {
                                    return@withContext AiOutcome.Error(msg ?: "حدث خطأ أثناء البث من Gemini")
                                }
                                break
                            }
                        }
                        line.isBlank() -> currentEvent = null
                    }
                }
            }
            if (full.isNotBlank()) AiOutcome.Success(full.toString().trim())
            else generateAnswer(request) // graceful fallback if server returned empty SSE
        } catch (ce: CancellationException) {
            if (full.isNotBlank()) AiOutcome.Success(full.toString().trim())
            else throw ce
        } catch (e: Exception) {
            if (full.isNotBlank()) AiOutcome.Success(full.toString().trim())
            else AiOutcome.Error("تعذر الاتصال بـ Gemini: ${e.message ?: "تحقق من اتصال الإنترنت"}")
        } finally {
            conn?.disconnect()
        }
    }

    override suspend fun extractFromImage(
        bytes: ByteArray,
        mimeType: String,
        hint: String?
    ): AiOutcome<ExtractionResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("أضف مفتاح Gemini API لاستخراج النصوص من الصور")
        }
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val prompt = buildString {
            append("استخرج كل النصوص الظاهرة في هذه الصورة حرفياً وبأعلى دقة (سواء كانت عربية أو إنجليزية أو مكتوبة بخط اليد)، ")
            append("وإذا كانت فاتورة أو جدولاً أو صورة توضيحية، لخّص الأرقام والعناصر والمحتوى المهم بشكل واضح ومنظم. ")
            if (!hint.isNullOrBlank()) append("ملاحظة من المستخدم: $hint. ")
            append("\nأعد النتيجة بهذا التنسيق فقط:\n")
            append("العنوان: <عنوان قصير مناسب>\n")
            append("الملخص: <سطر واحد يلخص الصورة>\n")
            append("النص:\n<كل النص والمعلومات المستخرجة>")
        }
        val input = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", prompt))
            put(
                JSONObject()
                    .put("type", "image")
                    .put("data", base64)
                    .put("mime_type", mimeType.ifBlank { "image/jpeg" })
            )
        }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            put("input", input)
        }
        when (val res = postInteraction(payload, readTimeoutMs = 65_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val out = GeminiResponseParser.extractOutputText(res.value)
                    ?: return@withContext AiOutcome.Error("استجابة فارغة من Gemini أثناء قراءة الصورة")
                AiOutcome.Success(GeminiResponseParser.parseExtractedBlock(out))
            }
        }
    }

    override suspend fun extractFromPdf(
        bytes: ByteArray,
        fileName: String
    ): AiOutcome<ExtractionResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("أضف مفتاح Gemini API لاستخراج النصوص من ملفات PDF")
        }
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val prompt = buildString {
            append("اقرأ هذا المستند PDF ($fileName) واستخرج محتواه الكامل بدقة (النصوص، العناوين، الجداول، الأرقام، والقوائم) بنفس لغته الأصلية دون اختصار المعلومات المهمة. ")
            append("\nأعد النتيجة بهذا التنسيق:\n")
            append("العنوان: <عنوان المستند>\n")
            append("الملخص: <ملخص مختصر في سطر أو سطرين>\n")
            append("النص:\n<المحتوى الكامل المستخرج>")
        }
        val input = JSONArray().apply {
            put(
                JSONObject()
                    .put("type", "document")
                    .put("data", base64)
                    .put("mime_type", "application/pdf")
            )
            put(JSONObject().put("type", "text").put("text", prompt))
        }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            put("input", input)
        }
        when (val res = postInteraction(payload, readTimeoutMs = 95_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val out = GeminiResponseParser.extractOutputText(res.value)
                    ?: return@withContext AiOutcome.Error("استجابة فارغة من Gemini أثناء قراءة PDF")
                AiOutcome.Success(
                    GeminiResponseParser.parseExtractedBlock(
                        rawText = out,
                        fallbackTitle = fileName.substringBeforeLast('.')
                    )
                )
            }
        }
    }

    override suspend fun transcribeAudio(
        bytes: ByteArray,
        mimeType: String,
        fileName: String
    ): AiOutcome<ExtractionResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("أضف مفتاح Gemini API لتفريغ التسجيلات الصوتية")
        }
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val safeMime = normalizeAudioMime(mimeType, fileName)
        val prompt = buildString {
            append("فرّغ هذا التسجيل الصوتي إلى نص واضح ودقيق بنفس اللغة واللهجة (مع فهم العربية الفصحى واللهجات العربية والمصطلحات الإنجليزية إن وجدت). ")
            append("لا تضف كلاماً من عندك، وحافظ على الأسماء والأرقام والتواريخ كما وردت.\n")
            append("أعد النتيجة بهذا التنسيق:\n")
            append("العنوان: <عنوان قصير للملاحظة الصوتية>\n")
            append("الملخص: <ملخص في سطر واحد>\n")
            append("النص:\n<التفريغ الكامل للتسجيل>")
        }
        val input = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", prompt))
            put(
                JSONObject()
                    .put("type", "audio")
                    .put("data", base64)
                    .put("mime_type", safeMime)
            )
        }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            put("input", input)
        }
        when (val res = postInteraction(payload, readTimeoutMs = 95_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val out = GeminiResponseParser.extractOutputText(res.value)
                    ?: return@withContext AiOutcome.Error("استجابة فارغة من Gemini أثناء تفريغ الصوت")
                AiOutcome.Success(
                    GeminiResponseParser.parseExtractedBlock(
                        rawText = out,
                        fallbackTitle = fileName.substringBeforeLast('.')
                    )
                )
            }
        }
    }

    fun buildInitialUserInputStep(request: AiAnswerRequest): JSONObject {
        val raw = buildRequestInput(request)
        val content = if (raw is JSONArray) raw else JSONArray().put(
            JSONObject().put("type", "text").put("text", raw.toString())
        )
        return JSONObject()
            .put("type", "user_input")
            .put("content", content)
    }

    suspend fun runAgentTurn(
        systemInstruction: String,
        historySteps: JSONArray,
        tools: JSONArray,
        readTimeoutMs: Int = 65_000
    ): AiOutcome<AgentTurnResponse> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("مفتاح Gemini API غير مضاف")
        }
        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            if (systemInstruction.isNotBlank()) put("system_instruction", systemInstruction)
            put("input", historySteps)
            if (tools.length() > 0) put("tools", tools)
        }
        when (val res = postInteraction(payload, readTimeoutMs = readTimeoutMs)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val root = runCatching { JSONObject(res.value) }.getOrNull()
                    ?: return@withContext AiOutcome.Error("استجابة غير صالحة من Gemini")
                val steps = root.optJSONArray("steps") ?: JSONArray()
                val calls = mutableListOf<AgentFunctionCall>()
                var usedSearch = false
                for (i in 0 until steps.length()) {
                    val step = steps.optJSONObject(i) ?: continue
                    when (step.optString("type")) {
                        "function_call" -> {
                            val id = step.optString("id", "fc_$i")
                            val name = step.optString("name", "")
                            val args = step.optJSONObject("arguments") ?: JSONObject()
                            if (name.isNotBlank()) calls.add(AgentFunctionCall(id, name, args))
                        }
                        "google_search_call", "google_search_result" -> usedSearch = true
                    }
                }
                val outText = GeminiResponseParser.extractOutputText(res.value)
                AiOutcome.Success(AgentTurnResponse(steps, calls, outText, usedSearch))
            }
        }
    }

    private fun buildRequestInput(request: AiAnswerRequest): Any {
        val binary = request.attachments.filter { it.kind != AttachmentKind.TEXT_DOC && it.bytes != null }
        val textDocs = request.attachments.filter { it.kind == AttachmentKind.TEXT_DOC && !it.extractedText.isNullOrBlank() }

        val combinedPrompt = buildString {
            if (textDocs.isNotEmpty()) {
                append("=== ملفات مرفقة في هذه الرسالة ===\n")
                textDocs.forEach { doc ->
                    append("الملف: ${doc.displayName}\n")
                    append(doc.extractedText!!.take(25_000))
                    append("\n---\n")
                }
                append("\n")
            }
            append(request.userPrompt)
        }

        if (binary.isEmpty()) return combinedPrompt

        return JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", combinedPrompt))
            binary.forEach { att ->
                val b64 = Base64.encodeToString(att.bytes, Base64.NO_WRAP)
                when (att.kind) {
                    AttachmentKind.IMAGE -> put(
                        JSONObject()
                            .put("type", "image")
                            .put("data", b64)
                            .put("mime_type", att.mimeType.ifBlank { "image/jpeg" })
                    )
                    AttachmentKind.PDF -> put(
                        JSONObject()
                            .put("type", "document")
                            .put("data", b64)
                            .put("mime_type", "application/pdf")
                    )
                    AttachmentKind.AUDIO -> put(
                        JSONObject()
                            .put("type", "audio")
                            .put("data", b64)
                            .put("mime_type", normalizeAudioMime(att.mimeType, att.displayName))
                    )
                    AttachmentKind.TEXT_DOC -> Unit
                }
            }
        }
    }

    private fun normalizeAudioMime(mimeType: String, fileName: String): String {
        val m = mimeType.lowercase()
        if (m.startsWith("audio/") && m != "audio/mpeg3") return m
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mp3"
            "m4a", "mp4" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            else -> "audio/mp4"
        }
    }

    private fun postInteraction(body: JSONObject, readTimeoutMs: Int): AiOutcome<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Api-Revision", API_REVISION)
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
            AiOutcome.Error("تعذر الاتصال بـ Gemini: ${e.message ?: "تحقق من اتصال الإنترنت"}")
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        private const val API_REVISION = "2026-05-20"
        private const val CONNECT_TIMEOUT_MS = 15_000
    }
}
