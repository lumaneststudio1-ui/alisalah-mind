package com.alisalah.mind.ui.components

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class MindTtsManager(
    context: Context,
    private val onSpeakingChanged: (Boolean, Long?) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var activeMessageId: Long? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val arLocale = Locale("ar")
                val res = tts?.setLanguage(arLocale)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                }
                tts?.setSpeechRate(1.0f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        onSpeakingChanged(true, activeMessageId)
                    }
                    override fun onDone(utteranceId: String?) {
                        activeMessageId = null
                        onSpeakingChanged(false, null)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        activeMessageId = null
                        onSpeakingChanged(false, null)
                    }
                })
                ready = true
            }
        }
    }

    fun toggleSpeak(messageId: Long, rawText: String) {
        if (!ready) return
        if (activeMessageId == messageId) {
            stop()
            return
        }
        val clean = rawText
            .replace(Regex("```[\\s\\S]*?```"), " مقطع برمجي. ")
            .replace(Regex("\\[مصدر\\s*\\d+]"), "")
            .replace(Regex("[*_`#]"), "")
            .trim()
        if (clean.isEmpty()) return
        activeMessageId = messageId
        onSpeakingChanged(true, messageId)
        tts?.speak(clean.take(3500), TextToSpeech.QUEUE_FLUSH, null, "msg_$messageId")
    }

    fun stop() {
        tts?.stop()
        activeMessageId = null
        onSpeakingChanged(false, null)
    }

    fun release() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }
}
