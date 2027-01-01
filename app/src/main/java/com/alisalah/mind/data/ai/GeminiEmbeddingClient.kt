package com.alisalah.mind.data.ai

import com.alisalah.mind.data.rag.SemanticVectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GeminiEmbeddingClient {

    private const val MODEL_RESOURCE = "models/${SemanticVectorMath.EMBEDDING_MODEL_ID}"
    private const val EMBED_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/$MODEL_RESOURCE:embedContent"
    private const val BATCH_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/$MODEL_RESOURCE:batchEmbedContents"

    const val MAX_BATCH_SIZE = 40

    /**
     * Generates an L2-normalized 768-dim embedding for a search query using RETRIEVAL_QUERY.
     */
    suspend fun embedQuery(apiKey: String, query: String): AiOutcome<FloatArray> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) {
                return@withContext AiOutcome.Error("مفتاح Gemini API غير مضاف")
            }
            val clean = query.trim().take(2_000)
            if (clean.isEmpty()) {
                return@withContext AiOutcome.Error("النص فارغ")
            }
            val body = JSONObject().apply {
                put("model", MODEL_RESOURCE)
                put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", clean))))
                put("taskType", "RETRIEVAL_QUERY")
                put("outputDimensionality", SemanticVectorMath.EMBEDDING_DIM)
            }
            postJson(EMBED_ENDPOINT, apiKey, body, connectTimeoutMs = 5_000, readTimeoutMs = 8_000).let { res ->
                when (res) {
                    is AiOutcome.Error -> res
                    is AiOutcome.Success -> {
                        val values = runCatching {
                            JSONObject(res.value).getJSONObject("embedding").getJSONArray("values")
                        }.getOrNull() ?: return@withContext AiOutcome.Error("لم يرجع متجه التضمين")
                        val vec = jsonArrayToFloats(values)
                        AiOutcome.Success(SemanticVectorMath.normalizeL2(vec))
                    }
                }
            }
        }

    /**
     * Generates L2-normalized 768-dim document embeddings in one HTTP call (up to 40 chunks).
     */
    suspend fun embedDocumentsBatch(
        apiKey: String,
        docs: List<Pair<String, String>>
    ): AiOutcome<List<FloatArray>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("مفتاح Gemini API غير مضاف")
        }
        if (docs.isEmpty()) return@withContext AiOutcome.Success(emptyList())

        val reqArray = JSONArray()
        for ((title, text) in docs) {
            val cleanText = text.trim().take(4_500)
            reqArray.put(
                JSONObject().apply {
                    put("model", MODEL_RESOURCE)
                    put(
                        "content",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", cleanText)))
                    )
                    put("taskType", "RETRIEVAL_DOCUMENT")
                    if (title.isNotBlank()) put("title", title.trim().take(120))
                    put("outputDimensionality", SemanticVectorMath.EMBEDDING_DIM)
                }
            )
        }
        val body = JSONObject().put("requests", reqArray)
        when (val res = postJson(BATCH_ENDPOINT, apiKey, body, connectTimeoutMs = 10_000, readTimeoutMs = 45_000)) {
            is AiOutcome.Error -> res
            is AiOutcome.Success -> {
                val embeddings = runCatching {
                    JSONObject(res.value).getJSONArray("embeddings")
                }.getOrNull() ?: return@withContext AiOutcome.Error("لم يرجع خادم Gemini قائمة المتجهات")
                if (embeddings.length() != docs.size) {
                    return@withContext AiOutcome.Error("عدد المتجهات غير مطابق لعدد المقاطع")
                }
                val out = buildList {
                    for (i in 0 until embeddings.length()) {
                        val arr = embeddings.getJSONObject(i).getJSONArray("values")
                        add(SemanticVectorMath.normalizeL2(jsonArrayToFloats(arr)))
                    }
                }
                AiOutcome.Success(out)
            }
        }
    }

    private fun jsonArrayToFloats(arr: JSONArray): FloatArray {
        val out = FloatArray(arr.length())
        for (i in 0 until arr.length()) out[i] = arr.getDouble(i).toFloat()
        return out
    }

    private fun postJson(
        endpoint: String,
        apiKey: String,
        body: JSONObject,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): AiOutcome<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            conn.outputStream.use { out ->
                out.write(body.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code in 200..299) AiOutcome.Success(text)
            else AiOutcome.Error(GeminiResponseParser.mapHttpErrorAr("Gemini Embedding", code, text))
        } catch (e: Exception) {
            AiOutcome.Error("تعذر الاتصال بخدمة البحث الدلالي: ${e.message ?: "تحقق من الإنترنت"}")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
