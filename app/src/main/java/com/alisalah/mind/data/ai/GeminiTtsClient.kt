package com.alisalah.mind.data.ai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
import java.util.concurrent.atomic.AtomicBoolean

data class DesignedVoiceResult(
    val voiceId: String,
    val displayName: String,
    val sampleWavBase64: String?
)

object GeminiTtsClient {

    private const val INTERACTIONS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val VOICES_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/voices"
    private const val API_REVISION = "2026-05-20"
    private const val DEFAULT_SAMPLE_RATE = 24_000
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 50_000

    /**
     * Streams speech from Gemini 3.8 TTS (raw 24 kHz 16-bit LE PCM) and plays it in real time via AudioTrack.
     * Returns whether any audio bytes started playing alongside the outcome so callers know whether safe fallback makes sense.
     */
    suspend fun streamAndPlay(
        apiKey: String,
        modelName: String,
        text: String,
        voiceName: String,
        style: String,
        cancelled: AtomicBoolean,
        onPlaybackStarted: () -> Unit = {}
    ): Pair<AiOutcome<Unit>, Boolean> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("مفتاح Gemini API غير مضاف") to false
        }
        val cleanText = GeminiResponseParser.cleanTextForSpeech(text)
        if (cleanText.isEmpty()) {
            return@withContext AiOutcome.Success(Unit) to false
        }

        val contentObj = JSONObject().apply {
            put("type", "text")
            put("text", cleanText)
            if (style.isNotBlank()) {
                put(
                    "annotations",
                    JSONArray().put(
                        JSONObject()
                            .put("type", "speech_metadata")
                            .put("style", style.trim())
                    )
                )
            }
        }

        val payload = JSONObject().apply {
            put("model", modelName)
            put("store", false)
            put("stream", true)
            put(
                "input",
                JSONArray().put(
                    JSONObject()
                        .put("type", "user_input")
                        .put("content", JSONArray().put(contentObj))
                )
            )
            put("response_format", JSONObject().put("type", "audio"))
            put(
                "generation_config",
                JSONObject().put(
                    "speech_config",
                    JSONArray().put(
                        JSONObject().put("voice", voiceName.trim().ifBlank { "Orus" })
                    )
                )
            )
        }

        var conn: HttpURLConnection? = null
        var audioTrack: AudioTrack? = null
        var startedPlayback = false
        var totalFramesWritten = 0L
        var carryByte: Byte? = null

        try {
            conn = (URL(INTERACTIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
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
                return@withContext AiOutcome.Error(
                    GeminiResponseParser.mapHttpErrorAr("Gemini TTS", code, errText)
                ) to false
            }

            fun writePcmChunk(base64Chunk: String) {
                if (cancelled.get()) return
                val raw = runCatching { Base64.decode(base64Chunk, Base64.DEFAULT) }.getOrNull() ?: return
                val (aligned, remainder) = GeminiResponseParser.alignEvenPcmBytes(carryByte, raw)
                carryByte = remainder
                if (aligned.isEmpty()) return

                if (audioTrack == null) {
                    val created = createPcmAudioTrack(DEFAULT_SAMPLE_RATE)
                    created.play()
                    audioTrack = created
                    startedPlayback = true
                    onPlaybackStarted()
                }
                val track = audioTrack ?: return
                var written = 0
                while (written < aligned.size && !cancelled.get()) {
                    val n = track.write(aligned, written, aligned.size - written, AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) break
                    written += n
                }
                totalFramesWritten += (written / 2L)
            }

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                var currentEvent: String? = null
                while (currentCoroutineContext().isActive && !cancelled.get()) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("event:") -> {
                            currentEvent = line.removePrefix("event:").trim()
                        }
                        line.startsWith("data:") -> {
                            val data = line.removePrefix("data:").trim()
                            val b64 = GeminiResponseParser.extractGeminiSseAudioBase64(currentEvent, data)
                            if (b64 != null) {
                                writePcmChunk(b64)
                            } else if (currentEvent == "error") {
                                val msg = runCatching {
                                    JSONObject(data).optJSONObject("error")?.optString("message")
                                }.getOrNull()
                                if (!startedPlayback) {
                                    return@withContext AiOutcome.Error(
                                        msg ?: "حدث خطأ أثناء توليد الصوت من Gemini"
                                    ) to false
                                }
                                break
                            }
                        }
                        line.isBlank() -> currentEvent = null
                    }
                }
            }

            if (!startedPlayback && !cancelled.get()) {
                // Graceful unary fallback if SSE completed without audio chunks
                val unary = fetchUnaryAudio(apiKey, payload.apply { remove("stream") })
                when (unary) {
                    is AiOutcome.Error -> return@withContext unary to false
                    is AiOutcome.Success -> {
                        val wavBytes = Base64.decode(unary.value, Base64.DEFAULT)
                        val (sr, pcm) = GeminiResponseParser.parseWavPcm(wavBytes)
                        val (aligned, _) = GeminiResponseParser.alignEvenPcmBytes(null, pcm)
                        if (aligned.isNotEmpty() && !cancelled.get()) {
                            val created = createPcmAudioTrack(sr)
                            created.play()
                            audioTrack = created
                            startedPlayback = true
                            onPlaybackStarted()
                            playAllAndDrain(created, aligned, cancelled)
                            totalFramesWritten = 0L // already drained
                        }
                    }
                }
            }

            // Wait cleanly until the hardware buffer finishes playing the final syllable
            val track = audioTrack
            if (track != null && totalFramesWritten > 0L && !cancelled.get()) {
                val maxWaitMs = ((totalFramesWritten * 1000L) / DEFAULT_SAMPLE_RATE).coerceAtMost(20_000L) + 1200L
                val deadline = System.currentTimeMillis() + maxWaitMs
                while (!cancelled.get() && currentCoroutineContext().isActive && System.currentTimeMillis() < deadline) {
                    val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                    if (played >= totalFramesWritten) break
                    Thread.sleep(45L)
                }
            }

            AiOutcome.Success(Unit) to startedPlayback
        } catch (_: CancellationException) {
            AiOutcome.Success(Unit) to startedPlayback
        } catch (e: Exception) {
            if (cancelled.get()) {
                AiOutcome.Success(Unit) to startedPlayback
            } else {
                AiOutcome.Error("تعذر توليد الصوت البشري: ${e.message ?: "تحقق من الإنترنت"}") to startedPlayback
            }
        } finally {
            runCatching { conn?.disconnect() }
            runCatching {
                audioTrack?.let { t ->
                    runCatching { t.pause() }
                    runCatching { t.flush() }
                    runCatching { t.stop() }
                    runCatching { t.release() }
                }
            }
        }
    }

    /**
     * Plays a WAV preview returned by Voice Design (POST /v1beta/voices).
     */
    suspend fun playWavBase64(wavBase64: String, cancelled: AtomicBoolean) = withContext(Dispatchers.IO) {
        val wavBytes = runCatching { Base64.decode(wavBase64, Base64.DEFAULT) }.getOrNull() ?: return@withContext
        val (sampleRate, pcm) = GeminiResponseParser.parseWavPcm(wavBytes)
        val (aligned, _) = GeminiResponseParser.alignEvenPcmBytes(null, pcm)
        if (aligned.isEmpty() || cancelled.get()) return@withContext
        var track: AudioTrack? = null
        try {
            track = createPcmAudioTrack(sampleRate)
            track.play()
            playAllAndDrain(track, aligned, cancelled)
        } finally {
            runCatching {
                track?.let { t ->
                    runCatching { t.pause() }
                    runCatching { t.flush() }
                    runCatching { t.stop() }
                    runCatching { t.release() }
                }
            }
        }
    }

    /**
     * Creates a persistent custom voice persona via Gemini API Voice Design (POST /v1beta/voices).
     */
    suspend fun designVoice(
        apiKey: String,
        displayName: String,
        description: String,
        gender: String = "male",
        languageCode: String = "ar"
    ): AiOutcome<DesignedVoiceResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiOutcome.Error("أضف مفتاح Gemini API أولاً")
        }
        val payload = JSONObject().apply {
            put("store", true)
            put(
                "voice",
                JSONObject().apply {
                    put("model", "gemini-3.8-flash-tts")
                    put("type", "prompted")
                    put("display_name", displayName.trim().ifBlank { "Yazan Voice" })
                    put("gender", gender)
                    put("language_code", languageCode)
                    put("prompted", JSONObject().put("input", description.trim()))
                }
            )
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(VOICES_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                return@withContext AiOutcome.Error(
                    GeminiResponseParser.mapHttpErrorAr("Voice Design", code, body)
                )
            }
            val obj = JSONObject(body)
            val id = obj.optString("id", "").takeIf { it.isNotBlank() }
                ?: return@withContext AiOutcome.Error("تم الطلب لكن لم يرجع معرّف صوت (voice_id)")
            val sampleB64 = obj.optJSONObject("sample_audio")?.optString("data")?.takeIf { it.isNotBlank() }
            AiOutcome.Success(
                DesignedVoiceResult(
                    voiceId = id,
                    displayName = obj.optString("display_name", displayName),
                    sampleWavBase64 = sampleB64
                )
            )
        } catch (e: Exception) {
            AiOutcome.Error("تعذر تصميم الصوت: ${e.message ?: "تحقق من اتصال الإنترنت"}")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun fetchUnaryAudio(apiKey: String, payload: JSONObject): AiOutcome<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(INTERACTIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Api-Revision", API_REVISION)
            }
            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                AiOutcome.Error(GeminiResponseParser.mapHttpErrorAr("Gemini TTS", code, text))
            } else {
                val b64 = GeminiResponseParser.extractOutputAudioBase64(text)
                if (b64 != null) AiOutcome.Success(b64)
                else AiOutcome.Error("لم يرجع Gemini صوتاً في الاستجابة")
            }
        } catch (e: Exception) {
            AiOutcome.Error("تعذر جلب الصوت: ${e.message ?: "تحقق من الإنترنت"}")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun createPcmAudioTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(8_192)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, 16_384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun playAllAndDrain(track: AudioTrack, pcm: ByteArray, cancelled: AtomicBoolean) {
        var offset = 0
        val chunkSize = 8_192
        while (offset < pcm.size && !cancelled.get()) {
            val len = minOf(chunkSize, pcm.size - offset)
            val n = track.write(pcm, offset, len, AudioTrack.WRITE_BLOCKING)
            if (n <= 0) break
            offset += n
        }
        val totalFrames = offset / 2L
        val maxWaitMs = ((totalFrames * 1000L) / track.sampleRate.coerceAtLeast(8_000)).coerceAtMost(30_000L) + 900L
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!cancelled.get() && System.currentTimeMillis() < deadline) {
            val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (played >= totalFrames) break
            Thread.sleep(45L)
        }
    }
}
