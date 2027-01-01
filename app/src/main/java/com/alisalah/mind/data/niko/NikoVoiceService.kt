package com.alisalah.mind.data.niko

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.alisalah.mind.MainActivity
import com.alisalah.mind.MindApp
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.GeminiResponseParser
import com.alisalah.mind.data.ai.GeminiTtsClient
import com.alisalah.mind.data.local.VoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class NikoVoiceService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeTtsJob: Job? = null
    private var activeTtsCancel = AtomicBoolean(false)

    private var isPaused = false
    private var isSpeaking = false
    private var isThinking = false
    private var awaitingCommandAfterWake = false
    private var destroyed = false
    private var activeVoiceSessionId: Long? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        startForegroundSafe(statusText = "يزن يستمع الآن — قل «يا يزن»")
        acquireWakeLock()
        initTts()
        _isRunning.value = true
        _statusText.value = "جاهز ويستمع لك (قل: يا يزن)"
        mainHandler.postDelayed({ startListeningCycle() }, 400L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                cancelActiveSpeech()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                isPaused = !isPaused
                if (isPaused) {
                    cancelActiveSpeech()
                    stopRecognizer()
                    _statusText.value = "موقوف مؤقتاً"
                    updateNotification("موقوف مؤقتاً — اضغط للاستئناف")
                } else {
                    _statusText.value = "جاهز ويستمع لك (قل: يا يزن)"
                    updateNotification("يزن يستمع الآن — قل «يا يزن»")
                    startListeningCycle()
                }
            }
        }
        return START_STICKY
    }

    private fun initTts() {
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale("ar"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                }
                tts?.setSpeechRate(1.03f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeaking = true
                    }

                    override fun onDone(utteranceId: String?) {
                        onSpeechFinished(utteranceId)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onSpeechFinished(utteranceId)
                    }
                })
                ttsReady = true
            }
        }
    }

    private fun onSpeechFinished(utteranceId: String?) {
        mainHandler.post {
            isSpeaking = false
            if (destroyed || isPaused || isThinking) return@post
            if (utteranceId == "wake_ack") {
                awaitingCommandAfterWake = true
                _statusText.value = "تفضّل، أسمعك الآن..."
                updateNotification("أسمع سؤالك الآن...")
            } else {
                awaitingCommandAfterWake = false
                _statusText.value = "جاهز ويستمع لك (قل: يا يزن)"
                updateNotification("يزن يستمع الآن — قل «يا يزن»")
            }
            scheduleRestart(350L)
        }
    }

    private fun cancelActiveSpeech() {
        activeTtsCancel.set(true)
        activeTtsJob?.cancel()
        activeTtsJob = null
        runCatching { tts?.stop() }
        isSpeaking = false
    }

    private fun speak(text: String, utteranceId: String) {
        cancelActiveSpeech()
        val clean = GeminiResponseParser.cleanTextForSpeech(text, maxChars = 1400)
        if (clean.isEmpty()) {
            onSpeechFinished(utteranceId)
            return
        }

        val settings = (application as MindApp).settingsStore.load()
        val modelId = settings.voiceEngine.modelId
        stopRecognizer()
        isSpeaking = true

        if (settings.voiceEngine != VoiceEngine.DEVICE && modelId != null && settings.geminiApiKey.isNotBlank()) {
            val cancelFlag = AtomicBoolean(false)
            activeTtsCancel = cancelFlag
            activeTtsJob = serviceScope.launch {
                val (outcome, playedAny) = GeminiTtsClient.streamAndPlay(
                    apiKey = settings.geminiApiKey,
                    modelName = modelId,
                    text = clean,
                    voiceName = settings.geminiTtsVoice,
                    style = settings.geminiTtsStyle,
                    cancelled = cancelFlag
                )
                if (cancelFlag.get()) return@launch
                if (outcome is AiOutcome.Error && !playedAny && settings.voiceFallbackToDevice && ttsReady) {
                    mainHandler.post {
                        if (!cancelFlag.get()) {
                            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                        }
                    }
                } else {
                    onSpeechFinished(utteranceId)
                }
            }
        } else if (ttsReady) {
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } else {
            onSpeechFinished(utteranceId)
        }
    }

    private fun startListeningCycle() {
        if (destroyed || isPaused || isSpeaking || isThinking) return
        mainHandler.post {
            if (destroyed || isPaused || isSpeaking || isThinking) return@post
            stopRecognizer()
            runCatching {
                val sr = if (SpeechRecognizer.isRecognitionAvailable(this)) {
                    SpeechRecognizer.createSpeechRecognizer(this)
                } else {
                    val compName = android.provider.Settings.Secure.getString(
                        contentResolver,
                        "voice_recognition_service"
                    )?.let { android.content.ComponentName.unflattenFromString(it) }
                    if (compName != null) SpeechRecognizer.createSpeechRecognizer(this, compName)
                    else SpeechRecognizer.createSpeechRecognizer(this)
                }
                sr.setRecognitionListener(listener)
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                }
                recognizer = sr
                sr.startListening(intent)
            }.onFailure {
                _statusText.value = "تعذر تشغيل الميكروفون: ${it.message ?: "أعد المحاولة"}"
                scheduleRestart(3000L)
            }
        }
    }

    private fun stopRecognizer() {
        mainHandler.post {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!destroyed && !isPaused && !isSpeaking && !isThinking) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private val restartRunnable = Runnable { startListeningCycle() }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            val backoff = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 2200L
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 700L
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 4000L
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    _statusText.value = "امنح إذن الميكروفون لتشغيل يزن الصوتي"
                    updateNotification("ينقص إذن الميكروفون")
                    stopSelf()
                    return
                }
                else -> 1800L
            }
            if (awaitingCommandAfterWake && error == SpeechRecognizer.ERROR_NO_MATCH) {
                awaitingCommandAfterWake = false
                _statusText.value = "جاهز ويستمع لك (قل: يا يزن)"
                updateNotification("يزن يستمع الآن — قل «يا يزن»")
            }
            scheduleRestart(backoff)
        }

        override fun onResults(results: Bundle?) {
            val heardList = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = heardList.firstOrNull().orEmpty().trim()
            if (best.isEmpty()) {
                scheduleRestart(700L)
                return
            }
            _lastHeard.value = best

            val app = application as MindApp
            val settings = app.settingsStore.load()

            if (awaitingCommandAfterWake) {
                awaitingCommandAfterWake = false
                handleSpokenQuestion(best)
                return
            }

            val wakeCheck = WakeWordMatcher.match(best, settings.wakeWords)
            if (wakeCheck.matched) {
                if (wakeCheck.commandAfterWakeWord.length >= 3) {
                    handleSpokenQuestion(wakeCheck.commandAfterWakeWord)
                } else {
                    speak("نعم، تفضّل!", "wake_ack")
                }
            } else {
                scheduleRestart(600L)
            }
        }
    }

    private fun handleSpokenQuestion(question: String) {
        isThinking = true
        stopRecognizer()
        _statusText.value = "أفكر في سؤالك: $question"
        updateNotification("يجيب على: ${question.take(40)}")

        serviceScope.launch {
            val app = application as MindApp
            val settings = app.settingsStore.load()
            val repo = app.repository
            val dao = app.database.mindDao()
            try {
                val sessionId = activeVoiceSessionId ?: repo.createSession(
                    title = "محادثة صوتية مع يزن",
                    collectionFilterId = null,
                    strictMode = false
                ).also { activeVoiceSessionId = it }

                repo.sendMessageStreaming(
                    sessionId = sessionId,
                    question = question,
                    collectionFilterId = null,
                    strictMode = false,
                    settings = settings,
                    onSourcesReady = {},
                    onStreamText = {}
                )

                val latest = dao.getMessages(sessionId).lastOrNull()?.content.orEmpty()
                val parsed = NikoActionParser.parse(latest)
                val replyText = parsed.visibleText.ifBlank { "تم التنفيذ." }

                // Show confirmation notification if Niko suggested an action
                parsed.actions.firstOrNull()?.let { action ->
                    postActionNotification(action)
                }

                isThinking = false
                if (settings.voiceAutoSpeakReply) {
                    mainHandler.post { speak(replyText, "voice_reply") }
                } else {
                    postReplyNotification(replyText)
                    scheduleRestart(900L)
                }
            } catch (e: Exception) {
                isThinking = false
                mainHandler.post { speak("عذراً، واجهت مشكلة في معالجة سؤالك.", "voice_err") }
            }
        }
    }

    private fun postReplyNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("رد يزن")
            .setContentText(text.take(120))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(600)))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID_REPLY, n)
    }

    private fun postActionNotification(action: NikoAction) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = PendingIntent.getActivity(
            this,
            11,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val label = "${action.type.labelAr}: ${action.recipient.ifBlank { action.title }}"
        val n = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("إجراء جاهز بتأكيدك")
            .setContentText(label)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID_ACTION, n)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AliSalahMind::NikoVoice24h").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // safe 12h cap; service re-creates cleanly
        }
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_SERVICE, "مساعد يزن الصوتي 24 ساعة", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERTS, "ردود وإجراءات يزن", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun buildServiceNotification(status: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, NikoVoiceService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, NikoVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("يزن الصوتي نشط")
            .setContentText(status)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, if (isPaused) "استئناف" else "إيقاف مؤقت", pauseIntent)
            .addAction(0, "إغلاق", stopIntent)
            .build()
    }

    private fun startForegroundSafe(statusText: String) {
        val notif = buildServiceNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID_SERVICE, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID_SERVICE, notif)
        }
    }

    private fun updateNotification(status: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID_SERVICE, buildServiceNotification(status))
    }

    override fun onDestroy() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        cancelActiveSpeech()
        stopRecognizer()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        serviceScope.cancel()
        _isRunning.value = false
        _statusText.value = "متوقف"
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_SERVICE = "niko_voice_service_channel"
        private const val CHANNEL_ALERTS = "niko_voice_alerts_channel"
        private const val NOTIF_ID_SERVICE = 4001
        private const val NOTIF_ID_REPLY = 4002
        private const val NOTIF_ID_ACTION = 4003
        private const val ACTION_STOP = "com.alisalah.mind.niko.STOP"
        private const val ACTION_TOGGLE_PAUSE = "com.alisalah.mind.niko.TOGGLE_PAUSE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _statusText = MutableStateFlow("متوقف")
        val statusText: StateFlow<String> = _statusText.asStateFlow()

        private val _lastHeard = MutableStateFlow("")
        val lastHeard: StateFlow<String> = _lastHeard.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, NikoVoiceService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NikoVoiceService::class.java))
        }
    }
}
