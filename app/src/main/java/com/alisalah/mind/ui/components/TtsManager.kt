package com.alisalah.mind.ui.components

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.GeminiResponseParser
import com.alisalah.mind.data.ai.GeminiTtsClient
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.VoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class MindTtsManager(
    context: Context,
    private val onSpeakingChanged: (Boolean, Long?) -> Unit,
    private val onInfo: (String) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var tts: TextToSpeech? = null
    private var deviceTtsReady = false
    private var activeMessageId: Long? = null
    private var currentSettings: AppSettingsState = AppSettingsState()

    private var activeJob: Job? = null
    private var activeCancelFlag = AtomicBoolean(false)

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale("ar"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                }
                tts?.setSpeechRate(1.0f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        notifyState(true, activeMessageId)
                    }

                    override fun onDone(utteranceId: String?) {
                        activeMessageId = null
                        notifyState(false, null)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        activeMessageId = null
                        notifyState(false, null)
                    }
                })
                deviceTtsReady = true
            }
        }
    }

    fun updateSettings(settings: AppSettingsState) {
        currentSettings = settings
    }

    fun toggleSpeak(messageId: Long, rawText: String) {
        if (activeMessageId == messageId) {
            stop()
            return
        }
        stop()

        val clean = GeminiResponseParser.cleanTextForSpeech(rawText, maxChars = 3000)
        if (clean.isEmpty()) return

        val settings = currentSettings
        activeMessageId = messageId
        notifyState(true, messageId)

        val modelId = settings.voiceEngine.modelId
        if (settings.voiceEngine != VoiceEngine.DEVICE && modelId != null && settings.geminiApiKey.isNotBlank()) {
            val cancelFlag = AtomicBoolean(false)
            activeCancelFlag = cancelFlag
            activeJob = scope.launch {
                val (outcome, playedAny) = GeminiTtsClient.streamAndPlay(
                    apiKey = settings.geminiApiKey,
                    modelName = modelId,
                    text = clean,
                    voiceName = settings.geminiTtsVoice,
                    style = settings.geminiTtsStyle,
                    cancelled = cancelFlag
                )
                if (cancelFlag.get()) return@launch
                if (outcome is AiOutcome.Error && !playedAny) {
                    if (settings.voiceFallbackToDevice && deviceTtsReady) {
                        notifyInfo("تحوّل مؤقتاً لصوت الهاتف (${outcome.messageAr})")
                        mainHandler.post {
                            if (!cancelFlag.get()) speakWithDevice(messageId, clean)
                        }
                    } else {
                        notifyInfo(outcome.messageAr)
                        activeMessageId = null
                        notifyState(false, null)
                    }
                } else {
                    activeMessageId = null
                    notifyState(false, null)
                }
            }
        } else {
            if (settings.voiceEngine != VoiceEngine.DEVICE && settings.geminiApiKey.isBlank()) {
                notifyInfo("أضف مفتاح Gemini API لاستخدام الصوت البشري — يعمل الآن بصوت الهاتف.")
            }
            speakWithDevice(messageId, clean)
        }
    }

    private fun speakWithDevice(messageId: Long, cleanText: String) {
        if (!deviceTtsReady) {
            activeMessageId = null
            notifyState(false, null)
            return
        }
        activeMessageId = messageId
        tts?.speak(cleanText.take(3500), TextToSpeech.QUEUE_FLUSH, null, "msg_$messageId")
    }

    fun stop() {
        activeCancelFlag.set(true)
        activeJob?.cancel()
        activeJob = null
        runCatching { tts?.stop() }
        activeMessageId = null
        notifyState(false, null)
    }

    fun release() {
        stop()
        scope.cancel()
        runCatching { tts?.shutdown() }
        tts = null
        deviceTtsReady = false
    }

    private fun notifyState(speaking: Boolean, id: Long?) {
        mainHandler.post { onSpeakingChanged(speaking, id) }
    }

    private fun notifyInfo(msg: String) {
        mainHandler.post { onInfo(msg) }
    }
}
