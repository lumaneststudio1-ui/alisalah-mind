package com.alisalah.mind.data.live

import org.json.JSONArray
import org.json.JSONObject

data class LiveToolCall(
    val id: String,
    val name: String,
    val arguments: JSONObject
)

data class LiveServerEvent(
    val audioChunksBase64: List<String> = emptyList(),
    val inputTranscript: String? = null,
    val outputTranscript: String? = null,
    val interrupted: Boolean = false,
    val turnComplete: Boolean = false,
    val setupComplete: Boolean = false,
    val toolCalls: List<LiveToolCall> = emptyList()
)

object GeminiLiveProtocol {

    const val LIVE_MODEL = "gemini-3.8-live"

    private val PREBUILT_VOICE_NAMES = setOf(
        "Zephyr", "Puck", "Charon", "Kore", "Fenrir", "Leda", "Orus", "Aoede",
        "Callirrhoe", "Autonoe", "Enceladus", "Iapetus", "Umbriel", "Algieba",
        "Despina", "Erinome", "Algenib", "Rasalgethi", "Laomedeia", "Achernar",
        "Alnilam", "Schedar", "Gacrux", "Pulcherrima", "Achird", "Zubenelgenubi",
        "Vindemiatrix", "Sadachbia", "Sadaltager", "Sulafat"
    )

    fun buildWebSocketUrl(apiKey: String): String {
        val encoded = apiKey.trim()
        return "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$encoded"
    }

    /**
     * Builds the exact Gemini 3.8 Live setup message (omits deprecated thinking_level,
     * proactive_audio: false, and enable_affective_dialog fields).
     */
    fun buildSetupJson(
        systemInstruction: String,
        preferredVoiceName: String,
        nonBlockingToolDeclarations: JSONArray = JSONArray()
    ): String {
        val genConfig = JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
        val safeVoice = preferredVoiceName.trim()
        if (safeVoice in PREBUILT_VOICE_NAMES) {
            genConfig.put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put(
                        "prebuiltVoiceConfig",
                        JSONObject().put("voiceName", safeVoice)
                    )
                )
            )
        }

        val setup = JSONObject()
            .put("model", "models/$LIVE_MODEL")
            .put("generationConfig", genConfig)
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())

        if (systemInstruction.isNotBlank()) {
            setup.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            )
        }
        if (nonBlockingToolDeclarations.length() > 0) {
            setup.put(
                "tools",
                JSONArray().put(JSONObject().put("functionDeclarations", nonBlockingToolDeclarations))
            )
        }
        return JSONObject().put("setup", setup).toString()
    }

    fun buildAudioChunkJson(pcmBase64: String): String {
        return JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("data", pcmBase64)
                    .put("mimeType", "audio/pcm;rate=16000")
            )
        ).toString()
    }

    fun buildVideoFrameJson(jpegBase64: String): String {
        return JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject()
                    .put("data", jpegBase64)
                    .put("mimeType", "image/jpeg")
            )
        ).toString()
    }

    fun buildTextMessageJson(text: String): String {
        return JSONObject().put(
            "realtimeInput",
            JSONObject().put("text", text)
        ).toString()
    }

    fun buildToolResponseJson(callId: String, name: String, resultText: String): String {
        return JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", callId)
                        .put("name", name)
                        .put("response", JSONObject().put("result", resultText))
                )
            )
        ).toString()
    }

    fun buildLiveToolDeclarations(): JSONArray {
        fun decl(name: String, desc: String, props: JSONObject, required: List<String> = emptyList()): JSONObject {
            val p = JSONObject().put("type", "OBJECT").put("properties", props)
            if (required.isNotEmpty()) p.put("required", JSONArray(required))
            return JSONObject()
                .put("name", name)
                .put("description", desc)
                .put("behavior", "NON_BLOCKING")
                .put("parameters", p)
        }
        return JSONArray().apply {
            put(
                decl(
                    "search_memory",
                    "Searches the user's personal knowledge vault for facts and notes.",
                    JSONObject().put("query", JSONObject().put("type", "STRING").put("description", "Search query")),
                    listOf("query")
                )
            )
            put(
                decl(
                    "save_memory",
                    "Saves or updates a personal fact or correction about the user.",
                    JSONObject()
                        .put("title", JSONObject().put("type", "STRING").put("description", "Short title"))
                        .put("content", JSONObject().put("type", "STRING").put("description", "Fact to remember")),
                    listOf("title", "content")
                )
            )
            put(
                decl(
                    "search_phone_files",
                    "Searches indexed files on the phone storage.",
                    JSONObject().put("query", JSONObject().put("type", "STRING").put("description", "Filename keyword")),
                    listOf("query")
                )
            )
            put(
                decl(
                    "get_device_status",
                    "Returns phone battery, time, and storage status.",
                    JSONObject()
                )
            )
            put(
                decl(
                    "get_recent_notifications",
                    "Reads recent messaging notifications.",
                    JSONObject().put("query", JSONObject().put("type", "STRING").put("description", "Optional filter"))
                )
            )
            put(
                decl(
                    "read_current_screen",
                    "Reads non-sensitive text visible on the current Android screen.",
                    JSONObject()
                )
            )
            put(
                decl(
                    "open_app",
                    "Opens an installed Android app (like محاسبي AI, معرضي, مشغّلي, وِرد, AntiGem) by name or package.",
                    JSONObject().put("app_name", JSONObject().put("type", "STRING").put("description", "App name")),
                    listOf("app_name")
                )
            )
            put(
                decl(
                    "navigate_phone",
                    "Navigates Android globally: back, home, recents, notifications, quick_settings, lock_screen, screenshot, power_dialog.",
                    JSONObject().put("action", JSONObject().put("type", "STRING").put("description", "back|home|recents|notifications|quick_settings|lock_screen|screenshot|power_dialog")),
                    listOf("action")
                )
            )
            put(
                decl(
                    "scroll_screen",
                    "Scrolls the current screen down, up, left, or right.",
                    JSONObject().put("direction", JSONObject().put("type", "STRING").put("description", "down|up|left|right")),
                    listOf("direction")
                )
            )
            put(
                decl(
                    "click_screen_element",
                    "Clicks a visible button or element by its label.",
                    JSONObject().put("label", JSONObject().put("type", "STRING").put("description", "Button text")),
                    listOf("label")
                )
            )
            put(
                decl(
                    "type_on_screen",
                    "Types text into a non-password input field on screen.",
                    JSONObject()
                        .put("text", JSONObject().put("type", "STRING").put("description", "Text to type"))
                        .put("field_hint", JSONObject().put("type", "STRING").put("description", "Optional field hint")),
                    listOf("text")
                )
            )
            put(
                decl(
                    "set_volume",
                    "Adjusts volume for media, ring, alarm, notification, or call.",
                    JSONObject()
                        .put("stream", JSONObject().put("type", "STRING").put("description", "media|ring|alarm|notification|call"))
                        .put("percent", JSONObject().put("type", "INTEGER").put("description", "0-100")),
                    listOf("stream")
                )
            )
            put(
                decl(
                    "set_sound_mode",
                    "Changes ringer or Do Not Disturb mode.",
                    JSONObject().put("mode", JSONObject().put("type", "STRING").put("description", "normal|vibrate|silent|dnd_on|dnd_off")),
                    listOf("mode")
                )
            )
            put(
                decl(
                    "set_brightness",
                    "Changes screen brightness percentage or auto brightness.",
                    JSONObject()
                        .put("percent", JSONObject().put("type", "INTEGER").put("description", "1-100"))
                        .put("auto", JSONObject().put("type", "BOOLEAN").put("description", "auto brightness"))
                )
            )
            put(
                decl(
                    "set_flashlight",
                    "Turns camera flashlight ON or OFF.",
                    JSONObject().put("enabled", JSONObject().put("type", "BOOLEAN").put("description", "true=ON, false=OFF")),
                    listOf("enabled")
                )
            )
            put(
                decl(
                    "handle_incoming_call",
                    "Answers or ends an incoming/active phone call.",
                    JSONObject().put("action", JSONObject().put("type", "STRING").put("description", "answer|end")),
                    listOf("action")
                )
            )
            put(
                decl(
                    "open_system_settings",
                    "Opens Android settings section (wifi, bluetooth, display, sound, battery, apps, location, accessibility, dnd, assistant, notifications).",
                    JSONObject().put("section", JSONObject().put("type", "STRING").put("description", "Settings section")),
                    listOf("section")
                )
            )
            put(
                decl(
                    "open_url",
                    "Opens an http or https URL in the browser.",
                    JSONObject().put("url", JSONObject().put("type", "STRING").put("description", "URL")),
                    listOf("url")
                )
            )
        }
    }

    fun parseServerEvent(rawJson: String): LiveServerEvent {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return LiveServerEvent()
        val setupDone = root.has("setupComplete")
        val audioChunks = mutableListOf<String>()
        var inputTr: String? = null
        var outputTr: String? = null
        var interrupted = false
        var turnComplete = false
        val calls = mutableListOf<LiveToolCall>()

        val sc = root.optJSONObject("serverContent")
        if (sc != null) {
            if (sc.optBoolean("interrupted", false)) interrupted = true
            if (sc.optBoolean("turnComplete", false)) turnComplete = true
            sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                inputTr = it
            }
            sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                outputTr = it
            }
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    val data = p.optJSONObject("inlineData")?.optString("data").orEmpty()
                    if (data.isNotEmpty()) audioChunks.add(data)
                }
            }
        }

        val tcArr = root.optJSONObject("toolCall")?.optJSONArray("functionCalls")
        if (tcArr != null) {
            for (i in 0 until tcArr.length()) {
                val c = tcArr.optJSONObject(i) ?: continue
                val name = c.optString("name", "")
                if (name.isBlank()) continue
                val id = c.optString("id", "live_fc_$i")
                val args = c.optJSONObject("args") ?: JSONObject()
                calls.add(LiveToolCall(id, name, args))
            }
        }

        return LiveServerEvent(
            audioChunksBase64 = audioChunks,
            inputTranscript = inputTr,
            outputTranscript = outputTr,
            interrupted = interrupted,
            turnComplete = turnComplete,
            setupComplete = setupDone,
            toolCalls = calls
        )
    }
}
