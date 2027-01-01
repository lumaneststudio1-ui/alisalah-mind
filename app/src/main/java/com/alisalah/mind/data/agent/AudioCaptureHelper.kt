package com.alisalah.mind.data.agent

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Thrown when AudioRecord opened normally and captured non-zero microphone samples,
 * but the user did not speak before the timeout. Allows continuous listening loops
 * to distinguish quiet pauses from fatal/silenced microphone errors.
 */
class NoSpeechTimeoutException(message: String) : IllegalStateException(message)

data class VadChunkDecision(
    val rms: Double,
    val maxAbs: Int,
    val isZeroChunk: Boolean,
    val speechActive: Boolean,
    val speechJustStarted: Boolean,
    val shouldEndSilence: Boolean,
    val shouldAbortSilentStream: Boolean,
    val shouldTimeoutNoSpeech: Boolean,
    val normAmplitude: Float
)

/**
 * Pure adaptive RMS Voice Activity Detector (unit-testable on JVM without Android AudioRecord).
 * Calibrates ambient noise floor from initial quiet chunks and tolerates soft speech
 * while quickly rejecting pure-zero silenced streams so we can fail over to another AudioSource.
 */
class AdaptiveVadDetector(
    private val minSpeechStartRms: Double = 220.0,
    private val maxSpeechStartRms: Double = 900.0,
    private val minSpeechContinueRms: Double = 150.0,
    private val maxSpeechContinueRms: Double = 620.0,
    private val silenceEndMs: Long = 1_400L,
    private val silentSourceProbeMs: Long = 900L,
    private val noSpeechTimeoutMs: Long = 7_500L
) {
    var noiseFloor: Double = 100.0
        private set
    var speechDetected: Boolean = false
        private set
    var maxRms: Double = 0.0
        private set
    var maxAbs: Int = 0
        private set
    var nonZeroChunks: Int = 0
        private set

    private var chunkIndex = 0
    private var quietSamples = 0
    private var aboveStartStreak = 0
    private var lastSpeechAtMs = 0L

    fun onChunk(rms: Double, chunkMaxAbs: Int, elapsedMs: Long): VadChunkDecision {
        val idx = chunkIndex++
        val isZero = chunkMaxAbs == 0
        if (!isZero) nonZeroChunks++
        if (rms > maxRms) maxRms = rms
        if (chunkMaxAbs > maxAbs) maxAbs = chunkMaxAbs

        val currentStartThreshold = (noiseFloor * 2.6).coerceIn(minSpeechStartRms, maxSpeechStartRms)
        val continueThreshold = (noiseFloor * 1.8).coerceIn(minSpeechContinueRms, maxSpeechContinueRms)

        // Adapt baseline only from early non-zero quiet frames below the current speech threshold
        // (skip idx == 0 to ignore orb tap thud, and never let soft speech raise the noise floor!)
        if (!speechDetected && idx >= 1 && !isZero && quietSamples < 6) {
            val isQuietBaseline = if (quietSamples == 0) rms < 380.0 else rms < currentStartThreshold
            if (isQuietBaseline) {
                noiseFloor = if (quietSamples == 0) {
                    rms.coerceIn(30.0, 420.0)
                } else {
                    (noiseFloor * 0.6 + rms * 0.4).coerceIn(30.0, 420.0)
                }
                quietSamples++
            }
        }

        val startThreshold = (noiseFloor * 2.6).coerceIn(minSpeechStartRms, maxSpeechStartRms)
        var speechJustStarted = false

        if (idx >= 1) {
            if (!speechDetected) {
                if (rms >= startThreshold) {
                    aboveStartStreak++
                    val strongHit = rms >= startThreshold * 1.45
                    if (strongHit || aboveStartStreak >= 2) {
                        speechDetected = true
                        speechJustStarted = true
                        lastSpeechAtMs = elapsedMs
                    }
                } else {
                    aboveStartStreak = 0
                }
            } else if (rms >= continueThreshold) {
                lastSpeechAtMs = elapsedMs
            }
        }

        val shouldEndSilence = speechDetected && (elapsedMs - lastSpeechAtMs >= silenceEndMs)
        val shouldAbortSilent = nonZeroChunks == 0 && elapsedMs >= silentSourceProbeMs
        val shouldTimeout = !speechDetected && elapsedMs >= noSpeechTimeoutMs
        val normAmp = sqrt((rms / 2400.0).coerceIn(0.0, 1.0)).toFloat()

        return VadChunkDecision(
            rms = rms,
            maxAbs = chunkMaxAbs,
            isZeroChunk = isZero,
            speechActive = speechDetected,
            speechJustStarted = speechJustStarted,
            shouldEndSilence = shouldEndSilence,
            shouldAbortSilentStream = shouldAbortSilent,
            shouldTimeoutNoSpeech = shouldTimeout,
            normAmplitude = normAmp
        )
    }
}

/**
 * Direct 16 kHz PCM AudioRecord capture with adaptive VAD, multi-source fallback
 * (MIC -> VOICE_RECOGNITION -> VOICE_COMMUNICATION), OS silence detection, and quiet gain boost.
 */
object AudioCaptureHelper {

    const val SAMPLE_RATE = 16_000
    private const val SILENCE_END_MS = 1_400L
    private const val SILENT_SOURCE_PROBE_MS = 900L
    private const val NO_SPEECH_TIMEOUT_MS = 7_500L
    private const val MAX_DURATION_MS = 18_000L
    private const val MAX_CONSECUTIVE_ZERO_READS = 40

    private val AUDIO_SOURCES = listOf(
        MediaRecorder.AudioSource.MIC to "MIC",
        MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
        MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION"
    )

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

        var anyInitSuccess = false
        var anySilenced = false
        var globalMaxAbs = 0
        var globalMaxRms = 0.0
        var lastInitError: String? = null

        for ((sourceId, sourceName) in AUDIO_SOURCES) {
            if (stopSignal.get()) break

            val attempt = captureSingleSource(
                audioSource = sourceId,
                sourceName = sourceName,
                bufferSize = bufferSize,
                stopSignal = stopSignal,
                onAmplitude = onAmplitude,
                onStatus = onStatus
            )
            if (attempt.initialized) anyInitSuccess = true
            if (attempt.wasSilenced) anySilenced = true
            if (attempt.maxAbs > globalMaxAbs) globalMaxAbs = attempt.maxAbs
            if (attempt.maxRms > globalMaxRms) globalMaxRms = attempt.maxRms
            if (attempt.initError != null) lastInitError = attempt.initError

            if (attempt.acceptedPcm != null) {
                val finalPcm = normalizePcm16IfQuiet(attempt.acceptedPcm)
                Log.d(
                    "AudioCapture",
                    "Accepted $sourceName: bytes=${finalPcm.size}, speech=${attempt.speechDetected}, " +
                        "maxRms=${attempt.maxRms.toInt()}, maxAbs=${attempt.maxAbs}, floor=${attempt.noiseFloor.toInt()}"
                )
                return@withContext Result.success(pcm16ToWavBytes(finalPcm, SAMPLE_RATE, 1, 16))
            }

            if (attempt.retryNextSource && !stopSignal.get()) {
                Log.w(
                    "AudioCapture",
                    "Source $sourceName unusable (init=${attempt.initialized}, silenced=${attempt.wasSilenced}, " +
                        "maxAbs=${attempt.maxAbs}, maxRms=${attempt.maxRms.toInt()}) -> trying next source"
                )
                delay(80L)
                continue
            }
            break
        }

        val failure: IllegalStateException = when {
            !anyInitSuccess -> IllegalStateException(
                lastInitError ?: "تعذر فتح الميكروفون — تحقق من منح الإذن أو أعد المحاولة."
            )
            anySilenced && globalMaxAbs == 0 -> IllegalStateException(
                "النظام كتم الميكروفون — أغلق أي تسجيل أو مكالمة أخرى، وأعد المحاولة."
            )
            globalMaxAbs == 0 -> IllegalStateException(
                "الميكروفون أرسل صمتاً كاملاً (0) — قد يكون تطبيق آخر يستخدمه حالياً."
            )
            else -> NoSpeechTimeoutException(
                "لم أسمع صوتاً واضحاً (أعلى شدة: ${globalMaxRms.toInt()}) — قرّب الهاتف وتكلّم بصوت أوضح."
            )
        }
        Log.w(
            "AudioCapture",
            "Capture failed: init=$anyInitSuccess, silenced=$anySilenced, maxAbs=$globalMaxAbs, maxRms=${globalMaxRms.toInt()}"
        )
        Result.failure(failure)
    }

    private data class CaptureAttemptResult(
        val initialized: Boolean,
        val initError: String? = null,
        val acceptedPcm: ByteArray? = null,
        val retryNextSource: Boolean = false,
        val wasSilenced: Boolean = false,
        val speechDetected: Boolean = false,
        val maxAbs: Int = 0,
        val maxRms: Double = 0.0,
        val noiseFloor: Double = 100.0
    )

    @SuppressLint("MissingPermission")
    private suspend fun captureSingleSource(
        audioSource: Int,
        sourceName: String,
        bufferSize: Int,
        stopSignal: AtomicBoolean,
        onAmplitude: (Float) -> Unit,
        onStatus: (String) -> Unit
    ): CaptureAttemptResult {
        val recorder = runCatching {
            AudioRecord(
                audioSource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrElse {
            return CaptureAttemptResult(
                initialized = false,
                initError = "تعذر فتح الميكروفون ($sourceName): ${it.message}",
                retryNextSource = true
            )
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return CaptureAttemptResult(
                initialized = false,
                initError = "تعذر تهيئة الميكروفون ($sourceName).",
                retryNextSource = true
            )
        }

        val silencedFlag = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())
        val callback: AudioManager.AudioRecordingCallback? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                        val mine = configs.firstOrNull { it.clientAudioSessionId == recorder.audioSessionId }
                        if (mine != null && mine.isClientSilenced) {
                            silencedFlag.set(true)
                            Log.w("AudioCapture", "OS marked $sourceName as isClientSilenced=true")
                        }
                    }
                }.also { cb ->
                    runCatching {
                        recorder.registerAudioRecordingCallback({ r -> mainHandler.post(r) }, cb)
                    }
                }
            } else {
                null
            }

        val pcmOut = ByteArrayOutputStream()
        val buf = ShortArray(1_600) // 100 ms per chunk at 16 kHz
        val vad = AdaptiveVadDetector(
            silenceEndMs = SILENCE_END_MS,
            silentSourceProbeMs = SILENT_SOURCE_PROBE_MS,
            noSpeechTimeoutMs = NO_SPEECH_TIMEOUT_MS
        )
        val startedAt = System.currentTimeMillis()
        var zeroReads = 0
        var abortedSilent = false

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                Log.w("AudioCapture", "$sourceName failed to enter RECORDSTATE_RECORDING")
                return CaptureAttemptResult(
                    initialized = false,
                    initError = "لم يبدأ تسجيل الميكروفون ($sourceName).",
                    retryNextSource = true
                )
            }
            Log.d("AudioCapture", "AudioRecord started ($sourceName, 16kHz, buf=$bufferSize)")

            while (!stopSignal.get()) {
                val read = recorder.read(buf, 0, buf.size)
                if (read == 0) {
                    zeroReads++
                    if (zeroReads >= MAX_CONSECUTIVE_ZERO_READS) {
                        Log.w("AudioCapture", "$sourceName returned 0 bytes repeatedly; switching source")
                        abortedSilent = true
                        break
                    }
                    delay(20L)
                    continue
                }
                if (read < 0) {
                    Log.w("AudioCapture", "$sourceName read error=$read")
                    if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                        abortedSilent = vad.maxAbs == 0
                        break
                    }
                    delay(20L)
                    continue
                }
                zeroReads = 0

                var sumSq = 0.0
                var chunkMaxAbs = 0
                val byteBuf = ByteBuffer.allocate(read * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until read) {
                    val s = buf[i]
                    val a = abs(s.toInt())
                    if (a > chunkMaxAbs) chunkMaxAbs = a
                    sumSq += s.toDouble() * s.toDouble()
                    byteBuf.putShort(s)
                }
                val rms = sqrt(sumSq / read.coerceAtLeast(1))
                val elapsed = System.currentTimeMillis() - startedAt
                val decision = vad.onChunk(rms, chunkMaxAbs, elapsed)
                onAmplitude(decision.normAmplitude)

                if (decision.speechJustStarted) {
                    Log.d(
                        "AudioCapture",
                        "Speech started on $sourceName at ${elapsed}ms (rms=${rms.toInt()}, floor=${vad.noiseFloor.toInt()})"
                    )
                    onStatus("ألتقط صوتك... (اضغط للإرسال)")
                }

                pcmOut.write(byteBuf.array())

                if (elapsed >= MAX_DURATION_MS) {
                    Log.d("AudioCapture", "Reached max utterance duration on $sourceName")
                    break
                }
                if (decision.shouldEndSilence) {
                    Log.d("AudioCapture", "Adaptive VAD ended utterance after ${elapsed}ms on $sourceName")
                    break
                }
                if (silencedFlag.get() && vad.nonZeroChunks == 0 && elapsed >= 450L) {
                    abortedSilent = true
                    break
                }
                if (decision.shouldAbortSilentStream) {
                    Log.w("AudioCapture", "Silent zero-only stream on $sourceName after ${elapsed}ms")
                    abortedSilent = true
                    break
                }
                if (decision.shouldTimeoutNoSpeech) {
                    Log.d(
                        "AudioCapture",
                        "No-speech timeout on $sourceName after ${elapsed}ms (maxRms=${vad.maxRms.toInt()}, maxAbs=${vad.maxAbs}, floor=${vad.noiseFloor.toInt()})"
                    )
                    break
                }
            }

            val rawPcm = pcmOut.toByteArray()
            val manualStop = stopSignal.get()
            val accept = (vad.speechDetected && rawPcm.size >= 8_000) ||
                shouldAcceptSoftCapture(
                    maxRms = vad.maxRms,
                    maxAbs = vad.maxAbs,
                    noiseFloor = vad.noiseFloor,
                    manualStop = manualStop,
                    pcmBytes = rawPcm.size
                )

            return if (accept) {
                CaptureAttemptResult(
                    initialized = true,
                    acceptedPcm = rawPcm,
                    wasSilenced = silencedFlag.get(),
                    speechDetected = vad.speechDetected,
                    maxAbs = vad.maxAbs,
                    maxRms = vad.maxRms,
                    noiseFloor = vad.noiseFloor
                )
            } else {
                CaptureAttemptResult(
                    initialized = true,
                    retryNextSource = abortedSilent || (silencedFlag.get() && vad.maxAbs == 0),
                    wasSilenced = silencedFlag.get(),
                    speechDetected = vad.speechDetected,
                    maxAbs = vad.maxAbs,
                    maxRms = vad.maxRms,
                    noiseFloor = vad.noiseFloor
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e("AudioCapture", "Recording error on $sourceName", e)
            return CaptureAttemptResult(
                initialized = true,
                initError = "خطأ أثناء التسجيل: ${e.message}",
                retryNextSource = vad.maxAbs == 0,
                wasSilenced = silencedFlag.get(),
                maxAbs = vad.maxAbs,
                maxRms = vad.maxRms,
                noiseFloor = vad.noiseFloor
            )
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && callback != null) {
                runCatching { recorder.unregisterAudioRecordingCallback(callback) }
            }
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    /**
     * Decides whether a recording that did not trip the primary VAD threshold still contains
     * enough genuine speech energy to send to Gemini rather than failing with "no speech".
     */
    fun shouldAcceptSoftCapture(
        maxRms: Double,
        maxAbs: Int,
        noiseFloor: Double,
        manualStop: Boolean,
        pcmBytes: Int
    ): Boolean {
        if (pcmBytes < 8_000) return false // < 0.25s at 16 kHz PCM16 mono
        if (manualStop && maxAbs >= 250 && pcmBytes >= 12_800) return true
        return maxAbs >= 450 && maxRms >= 150.0 && maxRms >= noiseFloor * 1.7 && pcmBytes >= 16_000
    }

    /**
     * Gently boosts quiet PCM16 speech so Gemini hears soft or distant voices clearly,
     * while leaving pure silence and already-loud audio untouched.
     */
    fun normalizePcm16IfQuiet(
        pcmData: ByteArray,
        targetPeak: Int = 20_000,
        maxGain: Float = 6.0f
    ): ByteArray {
        val sampleCount = pcmData.size / 2
        if (sampleCount == 0) return pcmData
        val inBuf = ByteBuffer.wrap(pcmData).order(ByteOrder.LITTLE_ENDIAN)
        var maxAbs = 0
        for (i in 0 until sampleCount) {
            val s = inBuf.getShort(i * 2).toInt()
            val a = abs(s)
            if (a > maxAbs) maxAbs = a
        }
        if (maxAbs < 350 || maxAbs > 14_000) return pcmData
        val gain = (targetPeak.toFloat() / maxAbs.toFloat()).coerceIn(1.0f, maxGain)
        if (gain <= 1.05f) return pcmData

        val out = ByteArray(sampleCount * 2)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            val scaled = (inBuf.getShort(i * 2) * gain).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outBuf.putShort(scaled.toShort())
        }
        return out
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
