package com.alisalah.mind.data.agent

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Direct 16 kHz PCM AudioRecord capture with simple RMS Silence VAD.
 * Completely bypasses flaky GoogleTTSRecognitionService background limits and
 * preserves native Yemeni/Arabic dialect for Gemini multimodal audio understanding.
 */
object AudioCaptureHelper {

    const val SAMPLE_RATE = 16_000
    private const val SPEECH_RMS_THRESHOLD = 950.0
    private const val SILENCE_END_MS = 1_350L
    private const val NO_SPEECH_TIMEOUT_MS = 6_500L
    private const val MAX_DURATION_MS = 16_000L

    @SuppressLint("MissingPermission")
    suspend fun recordUtteranceWav(
        stopSignal: AtomicBoolean,
        onAmplitude: (Float) -> Unit = {},
        onStatus: (String) -> Unit = {}
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3_200)
        val bufferSize = minBuf * 2

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrElse {
            return@withContext Result.failure(IllegalStateException("تعذر فتح الميكروفون: ${it.message}"))
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return@withContext Result.failure(IllegalStateException("تعذر تهيئة الميكروفون — تحقق من منح الإذن."))
        }

        val pcmOut = ByteArrayOutputStream()
        val buf = ShortArray(1_600) // 100 ms per chunk at 16 kHz
        val startedAt = System.currentTimeMillis()
        var speechDetected = false
        var lastSpeechAt = startedAt

        try {
            recorder.startRecording()
            Log.d("AudioCapture", "AudioRecord started (VOICE_RECOGNITION, 16kHz)")
            onStatus("أسمعك...")

            while (!stopSignal.get()) {
                val read = recorder.read(buf, 0, buf.size)
                if (read <= 0) {
                    if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) break
                    continue
                }

                var sumSq = 0.0
                val byteBuf = ByteBuffer.allocate(read * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until read) {
                    val s = buf[i]
                    sumSq += s.toDouble() * s.toDouble()
                    byteBuf.putShort(s)
                }
                val rms = sqrt(sumSq / read.coerceAtLeast(1))
                val normAmp = ((rms / 4500.0).toFloat()).coerceIn(0f, 1f)
                onAmplitude(normAmp)

                val now = System.currentTimeMillis()
                if (rms >= SPEECH_RMS_THRESHOLD) {
                    if (!speechDetected) {
                        speechDetected = true
                        onStatus("أسمعك...")
                    }
                    lastSpeechAt = now
                }

                pcmOut.write(byteBuf.array())

                val elapsed = now - startedAt
                if (elapsed >= MAX_DURATION_MS) {
                    Log.d("AudioCapture", "Reached max utterance duration")
                    break
                }
                if (speechDetected && now - lastSpeechAt >= SILENCE_END_MS) {
                    Log.d("AudioCapture", "Silence VAD ended utterance after ${elapsed}ms")
                    break
                }
                if (!speechDetected && elapsed >= NO_SPEECH_TIMEOUT_MS) {
                    Log.d("AudioCapture", "No speech timeout after ${elapsed}ms")
                    return@withContext Result.failure(IllegalStateException("لم أسمع صوتاً — اضغط على الكرة وتكلّم مباشرة."))
                }
            }

            val rawPcm = pcmOut.toByteArray()
            if (!speechDetected && rawPcm.size < SAMPLE_RATE) {
                return@withContext Result.failure(IllegalStateException("التسجيل قصير جداً — حاول مرة أخرى."))
            }
            if (rawPcm.size < 3_200) {
                return@withContext Result.failure(IllegalStateException("لم ألتقط كلاماً واضحاً."))
            }
            Log.d("AudioCapture", "Captured ${rawPcm.size} bytes PCM, speechDetected=$speechDetected")
            Result.success(pcm16ToWavBytes(rawPcm, SAMPLE_RATE, 1, 16))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e("AudioCapture", "Recording error", e)
            Result.failure(IllegalStateException("خطأ أثناء التسجيل: ${e.message}"))
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    /**
     * Wraps raw little-endian PCM16 mono bytes inside a valid RIFF/WAVE header.
     */
    fun pcm16ToWavBytes(
        pcmData: ByteArray,
        sampleRate: Int = SAMPLE_RATE,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcmData.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // AudioFormat = PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmData.size)
        }.array()
        return header + pcmData
    }
}
