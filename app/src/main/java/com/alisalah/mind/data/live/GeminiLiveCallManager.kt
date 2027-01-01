package com.alisalah.mind.data.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Base64
import android.util.Log
import com.alisalah.mind.data.agent.AgentToolExecutor
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.MindDao
import com.alisalah.mind.data.mcp.McpJsonCodec
import com.alisalah.mind.data.ai.GeminiResponseParser
import com.alisalah.mind.data.repository.MindRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class LiveCallState { IDLE, CONNECTING, LISTENING, SPEAKING, ERROR }

class GeminiLiveCallManager(
    private val context: Context,
    private val dao: MindDao,
    private val repo: MindRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var micJob: Job? = null
    private var setupTimeoutJob: Job? = null

    private val running = AtomicBoolean(false)
    private val setupDone = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private var carryPcmByte: Byte? = null

    private val _callState = MutableStateFlow(LiveCallState.IDLE)
    val callState: StateFlow<LiveCallState> = _callState.asStateFlow()

    private val _statusText = MutableStateFlow("")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _userTranscript = MutableStateFlow("")
    val userTranscript: StateFlow<String> = _userTranscript.asStateFlow()

    private val _assistantTranscript = MutableStateFlow("")
    val assistantTranscript: StateFlow<String> = _assistantTranscript.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    fun startCall(settings: AppSettingsState) {
        if (settings.geminiApiKey.isBlank()) {
            _callState.value = LiveCallState.ERROR
            _statusText.value = "أضف مفتاح Gemini API أولاً لبدء المكالمة الحيّة."
            return
        }
        stopCall()
        running.set(true)
        setupDone.set(false)
        muted.set(false)
        _isMuted.value = false
        _userTranscript.value = ""
        _assistantTranscript.value = ""
        _callState.value = LiveCallState.CONNECTING
        _statusText.value = "جارٍ الاتصال بـ ${settings.assistantName} الحيّ..."

        val mcpServers = McpJsonCodec.deserialize(settings.mcpServersJson).filter { it.enabled }
        val mcpTools = mcpServers.flatMap { it.cachedTools }
        val executor = AgentToolExecutor(context, dao, repo, settings, mcpServers, mcpTools)

        val sysPrompt = buildString {
            append("أنت «${settings.assistantName.ifBlank { "يزن" }}» في مكالمة صوتية حيّة مباشرة مع ")
            append(settings.userName.ifBlank { "صاحب الهاتف" })
            append(". تحدّث بعربية دافئة وطبيعية ومختصرة جداً كما لو كنت في مكالمة حقيقية مع صديق. ")
            if (settings.userBio.isNotBlank()) append("نبذة عنه: ${settings.userBio.take(400)}. ")
            if (settings.defaultDialect.isNotBlank()) append("الأسلوب: ${settings.defaultDialect}. ")
            append(settings.persona.systemHint)
        }

        val req = Request.Builder()
            .url(GeminiLiveProtocol.buildWebSocketUrl(settings.geminiApiKey))
            .build()

        initPlaybackTrack()

        setupTimeoutJob = scope.launch {
            delay(14_000L)
            if (running.get() && !setupDone.get()) {
                Log.w("GeminiLive", "Setup handshake timed out")
                _callState.value = LiveCallState.ERROR
                _statusText.value = "تأخر رد الخادم — تحقق من الإنترنت أو مفتاح Gemini API."
                runCatching { webSocket?.close(1000, "timeout") }
                cleanupAudio()
            }
        }

        webSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d("GeminiLive", "WebSocket opened, sending setup")
                val setup = GeminiLiveProtocol.buildSetupJson(
                    systemInstruction = sysPrompt,
                    preferredVoiceName = settings.geminiTtsVoice,
                    nonBlockingToolDeclarations = GeminiLiveProtocol.buildLiveToolDeclarations()
                )
                webSocket.send(setup)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // Gemini Live API sends JSON frames as binary WebSocket messages!
                handleServerJson(webSocket, bytes.utf8(), settings, executor)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerJson(webSocket, text, settings, executor)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.w("GeminiLive", "WebSocket closing code=$code reason=$reason")
                if (running.get() && code != 1000) {
                    _callState.value = LiveCallState.ERROR
                    _statusText.value = "أغلق الخادم الاتصال ($code): ${reason.ifBlank { "تحقق من النموذج أو المفتاح" }}"
                    cleanupAudio()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e("GeminiLive", "WebSocket failure code=${response?.code}", t)
                if (!running.get()) return
                setupTimeoutJob?.cancel()
                _callState.value = LiveCallState.ERROR
                val httpHint = response?.code?.let { " ($it)" }.orEmpty()
                _statusText.value = "فشل الاتصال$httpHint: ${t.message ?: "تحقق من الإنترنت"}"
                cleanupAudio()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d("GeminiLive", "WebSocket closed code=$code reason=$reason")
                setupTimeoutJob?.cancel()
                if (running.get() && code != 1000 && _callState.value != LiveCallState.ERROR) {
                    _callState.value = LiveCallState.ERROR
                    _statusText.value = "انقطع الاتصال ($code): ${reason.ifBlank { "أعد المحاولة" }}"
                    cleanupAudio()
                } else if (running.get() && code == 1000 && _callState.value != LiveCallState.ERROR) {
                    stopCall()
                }
            }
        })
    }

    private fun handleServerJson(
        webSocket: WebSocket,
        jsonText: String,
        settings: AppSettingsState,
        executor: AgentToolExecutor
    ) {
        if (!running.get()) return
        val ev = GeminiLiveProtocol.parseServerEvent(jsonText)
        if (ev.setupComplete && setupDone.compareAndSet(false, true)) {
            Log.d("GeminiLive", "setupComplete received — starting mic")
            setupTimeoutJob?.cancel()
            _callState.value = LiveCallState.LISTENING
            _statusText.value = "متصل — تحدّث الآن..."
            startMicStreaming(webSocket)
        }
        if (ev.interrupted) {
            flushPlaybackOnBargeIn()
            _callState.value = LiveCallState.LISTENING
            _statusText.value = "أسمعك الآن..."
        }
        ev.inputTranscript?.let { chunk ->
            _userTranscript.value = (_userTranscript.value + chunk).takeLast(320)
        }
        ev.outputTranscript?.let { chunk ->
            _assistantTranscript.value = (_assistantTranscript.value + chunk).takeLast(450)
        }
        if (ev.audioChunksBase64.isNotEmpty()) {
            _callState.value = LiveCallState.SPEAKING
            _statusText.value = "${settings.assistantName.ifBlank { "يزن" }} يتحدث..."
            for (b64 in ev.audioChunksBase64) {
                writeOutputAudio(b64)
            }
        }
        if (ev.turnComplete && _callState.value == LiveCallState.SPEAKING) {
            _callState.value = LiveCallState.LISTENING
            _statusText.value = "أسمعك الآن..."
        }
        if (ev.toolCalls.isNotEmpty()) {
            for (tc in ev.toolCalls) {
                scope.launch {
                    _statusText.value = "ينفّذ: ${tc.name}..."
                    val res = executor.execute(tc.name, tc.arguments)
                    webSocket.send(GeminiLiveProtocol.buildToolResponseJson(tc.id, tc.name, res.outputText))
                    if (running.get()) _statusText.value = "متصل — تحدّث الآن..."
                }
            }
        }
    }

    fun toggleMute() {
        val next = !muted.get()
        muted.set(next)
        _isMuted.value = next
        if (next) {
            _statusText.value = "الميكروفون مكتوم"
        } else if (_callState.value == LiveCallState.LISTENING) {
            _statusText.value = "أسمعك الآن..."
        }
    }

    fun sendVisionFrame(jpegBytes: ByteArray) {
        val ws = webSocket ?: return
        if (!running.get() || jpegBytes.isEmpty()) return
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        ws.send(GeminiLiveProtocol.buildVideoFrameJson(b64))
        ws.send(GeminiLiveProtocol.buildTextMessageJson("انظر إلى هذه الصورة المرسلة الآن وأخبرني باختصار ماذا ترى."))
        _statusText.value = "أُرسلت الصورة ليزن..."
    }

    fun stopCall() {
        running.set(false)
        setupDone.set(false)
        setupTimeoutJob?.cancel()
        setupTimeoutJob = null
        micJob?.cancel()
        micJob = null
        runCatching { webSocket?.close(1000, "User ended call") }
        webSocket = null
        cleanupAudio()
        _callState.value = LiveCallState.IDLE
        _statusText.value = ""
    }

    fun release() {
        stopCall()
        scope.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun startMicStreaming(ws: WebSocket) {
        micJob?.cancel()
        micJob = scope.launch {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3_200)
            val rec = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: return@launch
            audioRecord = rec

            runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
                }
            }

            runCatching { rec.startRecording() }.onFailure {
                _callState.value = LiveCallState.ERROR
                _statusText.value = "تعذر تشغيل الميكروفون."
                return@launch
            }

            val buf = ByteArray(3_200) // ~100ms chunks at 16kHz 16-bit mono
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0 && !muted.get()) {
                    val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                    ws.send(GeminiLiveProtocol.buildAudioChunkJson(b64))
                }
            }
        }
    }

    private fun initPlaybackTrack() {
        val sampleRate = 24_000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(8_192)
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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
            .build().apply { play() }
        carryPcmByte = null
    }

    private fun writeOutputAudio(base64Chunk: String) {
        val raw = runCatching { Base64.decode(base64Chunk, Base64.DEFAULT) }.getOrNull() ?: return
        val (aligned, rem) = GeminiResponseParser.alignEvenPcmBytes(carryPcmByte, raw)
        carryPcmByte = rem
        if (aligned.isEmpty()) return
        audioTrack?.write(aligned, 0, aligned.size, AudioTrack.WRITE_BLOCKING)
    }

    private fun flushPlaybackOnBargeIn() {
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        }
        carryPcmByte = null
    }

    private fun cleanupAudio() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        carryPcmByte = null
    }
}
