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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.alisalah.mind.MainActivity
import com.alisalah.mind.MindApp
import com.alisalah.mind.data.agent.AudioCaptureHelper
import com.alisalah.mind.data.agent.MindAccessibilityService
import com.alisalah.mind.data.agent.YazanScreenAgent
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.GeminiResponseParser
import com.alisalah.mind.data.ai.GeminiTtsClient
import com.alisalah.mind.data.local.VoiceEngine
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
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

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
    private var useLocaleFallback = false
    private var consecutiveErrors = 0
    private var wakeAudioJob: Job? = null
    private var wakeAudioStop = AtomicBoolean(false)
    @Volatile
    private var externalCapturePaused = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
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
            if (destroyed || isPaused || isThinking || externalCapturePaused) return@post
            if (utteranceId == "wake_ack") {
                // Hand off immediately to direct AudioRecord + Gemini Audio (bypasses flaky GoogleTTSRecognitionService!)
                captureFollowUpViaAudioRecord()
            } else {
                awaitingCommandAfterWake = false
                _statusText.value = "جاهز ويستمع لك (قل: يا يزن)"
                updateNotification("يزن يستمع الآن — قل «يا يزن»")
                scheduleRestart(350L)
            }
        }
    }

    private fun captureFollowUpViaAudioRecord() {
        val app = application as MindApp
        val settings = app.settingsStore.load()
        val a11ySvc = MindAccessibilityService.getInstance()
        if (settings.geminiApiKey.isBlank()) {
            awaitingCommandAfterWake = true
            _statusText.value = "تفضّل، أسمعك الآن..."
            scheduleRestart(250L)
            return
        }
        isThinking = true
        val stopFlag = AtomicBoolean(false)
        wakeAudioStop = stopFlag
        _statusText.value = "أسمع سؤالك الآن..."
        updateNotification("يزن يستمع لطلبك...")

        wakeAudioJob = serviceScope.launch {
            // Wait for SpeechRecognizer to finish releasing Google's mic session before opening AudioRecord
            stopRecognizerAndWait()
            val wavRes = AudioCaptureHelper.recordUtteranceWav(
                stopSignal = stopFlag,
                onStatus = { msg -> _statusText.value = msg }
            )
            val wav = wavRes.getOrElse {
                Log.w("NikoVoice", "AudioRecord follow-up failed: ${it.message}")
                isThinking = false
                _statusText.value = it.message ?: "لم أسمع صوتاً"
                scheduleRestart(600L)
                return@launch
            }
            if (a11ySvc != null) {
                val res = YazanScreenAgent.runAutonomousTask(
                    context = this@NikoVoiceService,
                    service = a11ySvc,
                    settings = settings,
                    dao = app.database.mindDao(),
                    repo = app.repository,
                    initialAudioWav = wav,
                    cancelFlag = stopFlag,
                    overlay = null,
                    speakFinalReply = false
                )
                val reply = res.getOrElse { it.message ?: "تم التنفيذ" }
                isThinking = false
                if (settings.voiceAutoSpeakReply) {
                    mainHandler.post { speak(reply, "voice_reply") }
                } else {
                    postReplyNotification(reply)
                    scheduleRestart(700L)
                }
            } else {
                isThinking = false
                _statusText.value = "فعّل «تحكم وقارئ شاشة يزن» لتنفيذ الأوامر على الشاشة"
                mainHandler.post { speak("فعّل تسهيلات الاستخدام ليزن حتى أتحكم بالشاشة، أو استخدم المكالمة الحيّة.", "voice_err") }
            }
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
        if (destroyed || isPaused || isSpeaking || isThinking || externalCapturePaused) return
        mainHandler.post {
            if (destroyed || isPaused || isSpeaking || isThinking || externalCapturePaused) return@post
            stopRecognizerImmediate()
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
                    if (!useLocaleFallback) {
                        val tag = Locale.getDefault().toLanguageTag().takeIf { it.startsWith("ar") } ?: "ar-SA"
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                    }
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                }
                recognizer = sr
                Log.d("NikoVoice", "Starting SpeechRecognizer (fallbackNoLocale=$useLocaleFallback)")
                sr.startListening(intent)
            }.onFailure {
                Log.e("NikoVoice", "SpeechRecognizer start failed", it)
                _statusText.value = "اضغط على الكرة العائمة للتحدث مباشرة (تعذر الاستماع الخلفي: ${it.message ?: "خطأ"})"
                scheduleRestart(3500L)
            }
        }
    }

    private fun stopRecognizerImmediate() {
        mainHandler.removeCallbacks(restartRunnable)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun stopRecognizer() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            stopRecognizerImmediate()
        } else {
            mainHandler.post { stopRecognizerImmediate() }
        }
    }

    private suspend fun stopRecognizerAndWait(settleMs: Long = 220L) {
        suspendCancellableCoroutine<Unit> { cont ->
            if (Looper.myLooper() == Looper.getMainLooper()) {
                stopRecognizerImmediate()
                if (cont.isActive) cont.resume(Unit)
            } else {
                mainHandler.post {
                    stopRecognizerImmediate()
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }
        if (settleMs > 0L) delay(settleMs)
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!destroyed && !isPaused && !isSpeaking && !isThinking && !externalCapturePaused) {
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
            if (destroyed || externalCapturePaused) return
            consecutiveErrors++
            Log.w("NikoVoice", "SpeechRecognizer onError code=$error count=$consecutiveErrors")
            if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            ) {
                useLocaleFallback = true
            }
            val humanErr = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "مشكلة في الميكروفون"
                SpeechRecognizer.ERROR_CLIENT -> "اضغط الكرة العائمة للتحدث مباشرة"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "لا يوجد اتصال للتعرّف الخلفي — استخدم الكرة العائمة"
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "حزمة العربية غير متاحة في محرك Google — سأحاول بلغة النظام"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "محرّك الصوت مشغول — يعيد المحاولة"
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "كثرة طلبات Google STT — استخدم الكرة العائمة"
                SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "انقطع محرك Google — يعيد الاتصال"
                else -> null
            }
            if (humanErr != null && consecutiveErrors >= 2) {
                _statusText.value = humanErr
            }
            val backoff = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 2500L
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 800L
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> 5000L
                SpeechRecognizer.ERROR_CLIENT -> 4000L
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    _statusText.value = "امنح إذن الميكروفون لتشغيل يزن الصوتي"
                    updateNotification("ينقص إذن الميكروفون")
                    stopSelf()
                    return
                }
                else -> 2200L
            }
            if (awaitingCommandAfterWake && error == SpeechRecognizer.ERROR_NO_MATCH) {
                awaitingCommandAfterWake = false
                _statusText.value = "جاهز ويستمع لك (قل: يا يزن)"
                updateNotification("يزن يستمع الآن — قل «يا يزن»")
            }
            scheduleRestart(backoff)
        }

        override fun onResults(results: Bundle?) {
            if (destroyed || externalCapturePaused) return
            consecutiveErrors = 0
            val heardList = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = heardList.firstOrNull().orEmpty().trim()
            Log.d("NikoVoice", "SpeechRecognizer heard: '$best'")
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
            val a11ySvc = MindAccessibilityService.getInstance()
            try {
                // If Accessibility is enabled and Gemini API is ready, let YazanScreenAgent handle screen/app tasks directly!
                if (a11ySvc != null && settings.geminiApiKey.isNotBlank()) {
                    val agentRes = YazanScreenAgent.runAutonomousTask(
                        context = this@NikoVoiceService,
                        service = a11ySvc,
                        settings = settings,
                        dao = dao,
                        repo = repo,
                        initialTextGoal = question,
                        cancelFlag = AtomicBoolean(false),
                        overlay = null,
                        speakFinalReply = false
                    )
                    val replyText = agentRes.getOrElse { it.message ?: "تم التنفيذ." }
                    isThinking = false
                    if (settings.voiceAutoSpeakReply) {
                        mainHandler.post { speak(replyText, "voice_reply") }
                    } else {
                        postReplyNotification(replyText)
                        scheduleRestart(900L)
                    }
                    return@launch
                }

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
        wakeAudioStop.set(true)
        wakeAudioJob?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        cancelActiveSpeech()
        stopRecognizer()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        serviceScope.cancel()
        if (instanceRef?.get() === this) instanceRef = null
        _isRunning.value = false
        _statusText.value = "متوقف"
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<NikoVoiceService>? = null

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

        /**
         * Temporarily releases the SpeechRecognizer microphone session so the floating orb's
         * direct AudioRecord capture does not collide with Google's RecognitionService.
         */
        suspend fun pauseForExternalCapture(): Boolean {
            val svc = instanceRef?.get() ?: return false
            if (svc.destroyed) return false
            svc.externalCapturePaused = true
            svc.wakeAudioStop.set(true)
            svc.wakeAudioJob?.cancel()
            svc.stopRecognizerAndWait(settleMs = 220L)
            return true
        }

        fun resumeAfterExternalCapture() {
            val svc = instanceRef?.get() ?: return
            if (svc.destroyed) return
            svc.externalCapturePaused = false
            svc.scheduleRestart(450L)
        }
    }
}
