package com.alisalah.mind.data.local

import android.content.Context
import android.content.SharedPreferences
import com.alisalah.mind.data.niko.PrivacyGuard

enum class ThemeMode(val labelAr: String) {
    SYSTEM("تلقائي (حسب النظام)"),
    DARK("داكن AMOLED"),
    LIGHT("فاتح One UI")
}

enum class ProviderType(val id: String, val labelAr: String) {
    GEMINI("gemini", "Gemini API"),
    OPENAI_COMPATIBLE("openai_compat", "OpenRouter / OpenAI / محلي")
}

enum class VoiceEngine(val id: String, val labelAr: String, val modelId: String?) {
    DEVICE("device", "صوت الهاتف (بدون نت)", null),
    GEMINI_LITE("gemini_lite", "Gemini 3.8 Flash-Lite (سريع)", "gemini-3.8-flash-lite-tts"),
    GEMINI_FLASH("gemini_flash", "Gemini 3.8 Flash (أعلى جودة)", "gemini-3.8-flash-tts")
}

enum class AssistantPersona(val id: String, val labelAr: String, val systemHint: String) {
    PERSONAL("personal", "يزن الشخصي", "تصرّف كمساعد وصديق شخصي دافئ وطبيعي ومختصر."),
    CODER("coder", "مبرمج ومهندس", "تصرّف كمهندس برمجيات خبير: قدّم حلولاً تقنية دقيقة وكوداً عملياً منظماً."),
    ACCOUNTANT("accountant", "محاسب ومحلل مالي", "تصرّف كمحاسب ومحلل مالي دقيق: وضّح الأرقام والعمليات والحسابات بترتيب."),
    RESEARCHER("researcher", "باحث وموثّق", "تصرّف كباحث محترف: لخّص الأدلة والمقارنات بموضوعية ووضوح.")
}

data class AppSettingsState(
    val providerType: ProviderType = ProviderType.GEMINI,
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val openAiBaseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val openAiApiKey: String = "",
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    val strictModeDefault: Boolean = true,
    val assistantName: String = "يزن",
    val customInstructions: String = "",
    val themeMode: ThemeMode = ThemeMode.DARK,
    // Niko Personalization & Phone Context
    val nikoEnabled: Boolean = true,
    val userName: String = "",
    val userBio: String = "",
    val defaultDialect: String = "لهجة ودّية طبيعية وسلسة بالعربية",
    val communicationStyleSamples: String = "",
    val notifCaptureEnabled: Boolean = false,
    val allowedNotifPackages: Set<String> = PrivacyGuard.DEFAULT_ALLOWED_MESSAGING_PACKAGES,
    val rootEnabled: Boolean = false,
    val rootScanPath: String = "/sdcard/Download",
    // 24/7 Always-On Voice Assistant
    val alwaysOnVoiceEnabled: Boolean = false,
    val wakeWords: String = "يا يزن, يزن, يا عقلي, عقلي",
    val voiceAutoSpeakReply: Boolean = true,
    val voiceStartOnBoot: Boolean = false,
    // Human-like TTS (Gemini 3.8 TTS + fallback)
    val voiceEngine: VoiceEngine = VoiceEngine.GEMINI_LITE,
    val geminiTtsVoice: String = DEFAULT_TTS_VOICE,
    val geminiTtsStyle: String = DEFAULT_TTS_STYLE,
    val voiceFallbackToDevice: Boolean = true,
    // Hybrid Semantic Search (Gemini Embedding 001 + local BM25 RRF)
    val semanticSearchEnabled: Boolean = true,
    // Smart Auto-Organization & Deduplication
    val autoOrganizeOnSave: Boolean = true,
    // Autonomous Agent (Phase 1) & MCP/Screen (Phase 2)
    val agentModeEnabled: Boolean = true,
    val agentGoogleSearchEnabled: Boolean = true,
    val agentAutoMemoryEnabled: Boolean = true,
    val agentShellEnabled: Boolean = false,
    val mcpServersJson: String = "[]",
    // Phase 4: Personas, Biometric Lock & Daily Brief
    val persona: AssistantPersona = AssistantPersona.PERSONAL,
    val biometricLockEnabled: Boolean = false,
    val dailyBriefEnabled: Boolean = false,
    val dailyBriefHour: Int = 8,
    val dailyBriefMinute: Int = 0,
    // Piaaz-beating Floating Orb & Visual Screen Agent (v7.0+)
    val floatingOrbEnabled: Boolean = true,
    val screenAgentVisionEnabled: Boolean = true,
    val continuousOrbListening: Boolean = true
) {
    val canUseGeminiTts: Boolean
        get() = voiceEngine != VoiceEngine.DEVICE && geminiApiKey.isNotBlank()
    val activeApiKey: String
        get() = when (providerType) {
            ProviderType.GEMINI -> geminiApiKey
            ProviderType.OPENAI_COMPATIBLE -> openAiApiKey
        }

    val activeModel: String
        get() = when (providerType) {
            ProviderType.GEMINI -> geminiModel.ifBlank { DEFAULT_GEMINI_MODEL }
            ProviderType.OPENAI_COMPATIBLE -> openAiModel.ifBlank { DEFAULT_OPENAI_MODEL }
        }

    val hasActiveCredentials: Boolean
        get() = when (providerType) {
            ProviderType.GEMINI -> geminiApiKey.isNotBlank()
            ProviderType.OPENAI_COMPATIBLE -> openAiBaseUrl.isNotBlank() &&
                (openAiApiKey.isNotBlank() || isLocalUrl(openAiBaseUrl))
        }

    private fun isLocalUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("localhost") || lower.contains("127.0.0.1") ||
            lower.contains("192.168.") || lower.contains("10.0.")
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val DEFAULT_OPENAI_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_OPENAI_MODEL = "google/gemini-2.5-flash"
        const val DEFAULT_TTS_VOICE = "Orus"
        const val DEFAULT_TTS_STYLE = "warm, calm, natural Arabic friend, clear conversational pace"

        val RECOMMENDED_GEMINI_MODELS = listOf(
            "gemini-3.5-flash-lite" to "سريع واقتصادي (موصى به)",
            "gemini-3.8-flash" to "ذكي ومتوازن للمهام المعقدة",
            "gemini-3.1-flash-lite" to "الأخف والأسرع"
        )

        val RECOMMENDED_TTS_VOICES = listOf(
            "Orus" to "هادئ وواضح (رجالي)",
            "Achird" to "ودّي ودافئ (رجالي)",
            "Charon" to "عميق ومعلوماتي (رجالي)",
            "Puck" to "نشيط وحيوي (رجالي)",
            "Alnilam" to "واثق وحازم (رجالي)",
            "Rasalgethi" to "رزين ومفسّر (رجالي)",
            "Sulafat" to "دافئ وناعم",
            "Kore" to "واضح ومتزن (نسائي)",
            "Aoede" to "خفيف وسلس (نسائي)"
        )
    }
}

class AppSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettingsState {
        val providerId = prefs.getString(KEY_PROVIDER, ProviderType.GEMINI.id)
        val provider = ProviderType.entries.firstOrNull { it.id == providerId } ?: ProviderType.GEMINI
        val themeName = prefs.getString(KEY_THEME, ThemeMode.DARK.name)
        val theme = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.DARK
        val voiceEngineId = prefs.getString(KEY_VOICE_ENGINE, VoiceEngine.GEMINI_LITE.id)
        val voiceEngine = VoiceEngine.entries.firstOrNull { it.id == voiceEngineId } ?: VoiceEngine.GEMINI_LITE
        val personaId = prefs.getString(KEY_PERSONA, AssistantPersona.PERSONAL.id)
        val persona = AssistantPersona.entries.firstOrNull { it.id == personaId } ?: AssistantPersona.PERSONAL

        val geminiEnc = prefs.getString(KEY_GEMINI_API_KEY_ENC, "").orEmpty()
        val rawAssistantName = prefs.getString(KEY_ASSISTANT_NAME, "يزن").orEmpty().ifBlank { "يزن" }
        val migratedAssistantName = if (rawAssistantName == "نيكو") "يزن" else rawAssistantName
        val rawWakeWords = prefs.getString(KEY_WAKE_WORDS, "يا يزن, يزن, يا عقلي, عقلي").orEmpty().ifBlank { "يا يزن, يزن, يا عقلي, عقلي" }
        val migratedWakeWords = rawWakeWords.replace("نيكو", "يزن")
        val openAiEnc = prefs.getString(KEY_OPENAI_API_KEY_ENC, "").orEmpty()
        val allowedPkgs = prefs.getStringSet(
            KEY_ALLOWED_NOTIF_PKGS,
            PrivacyGuard.DEFAULT_ALLOWED_MESSAGING_PACKAGES
        )?.toSet() ?: PrivacyGuard.DEFAULT_ALLOWED_MESSAGING_PACKAGES

        return AppSettingsState(
            providerType = provider,
            geminiApiKey = KeystoreCipher.decrypt(geminiEnc),
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, AppSettingsState.DEFAULT_GEMINI_MODEL)
                .orEmpty().ifBlank { AppSettingsState.DEFAULT_GEMINI_MODEL },
            openAiBaseUrl = prefs.getString(KEY_OPENAI_BASE_URL, AppSettingsState.DEFAULT_OPENAI_BASE_URL)
                .orEmpty().ifBlank { AppSettingsState.DEFAULT_OPENAI_BASE_URL },
            openAiApiKey = KeystoreCipher.decrypt(openAiEnc),
            openAiModel = prefs.getString(KEY_OPENAI_MODEL, AppSettingsState.DEFAULT_OPENAI_MODEL)
                .orEmpty().ifBlank { AppSettingsState.DEFAULT_OPENAI_MODEL },
            strictModeDefault = prefs.getBoolean(KEY_STRICT_MODE, true),
            assistantName = migratedAssistantName,
            customInstructions = prefs.getString(KEY_CUSTOM_INSTRUCTIONS, "").orEmpty(),
            themeMode = theme,
            nikoEnabled = prefs.getBoolean(KEY_NIKO_ENABLED, true),
            userName = prefs.getString(KEY_USER_NAME, "").orEmpty(),
            userBio = prefs.getString(KEY_USER_BIO, "").orEmpty(),
            defaultDialect = prefs.getString(KEY_DEFAULT_DIALECT, "لهجة ودّية طبيعية وسلسة بالعربية").orEmpty(),
            communicationStyleSamples = prefs.getString(KEY_STYLE_SAMPLES, "").orEmpty(),
            notifCaptureEnabled = prefs.getBoolean(KEY_NOTIF_CAPTURE, false),
            allowedNotifPackages = allowedPkgs,
            rootEnabled = prefs.getBoolean(KEY_ROOT_ENABLED, false),
            rootScanPath = prefs.getString(KEY_ROOT_SCAN_PATH, "/sdcard/Download").orEmpty().ifBlank { "/sdcard/Download" },
            alwaysOnVoiceEnabled = prefs.getBoolean(KEY_VOICE_24H, false),
            wakeWords = migratedWakeWords,
            voiceAutoSpeakReply = prefs.getBoolean(KEY_VOICE_AUTO_SPEAK, true),
            voiceStartOnBoot = prefs.getBoolean(KEY_VOICE_BOOT, false),
            voiceEngine = voiceEngine,
            geminiTtsVoice = prefs.getString(KEY_GEMINI_TTS_VOICE, AppSettingsState.DEFAULT_TTS_VOICE)
                .orEmpty().ifBlank { AppSettingsState.DEFAULT_TTS_VOICE },
            geminiTtsStyle = prefs.getString(KEY_GEMINI_TTS_STYLE, AppSettingsState.DEFAULT_TTS_STYLE)
                .orEmpty(),
            voiceFallbackToDevice = prefs.getBoolean(KEY_VOICE_FALLBACK_DEVICE, true),
            semanticSearchEnabled = prefs.getBoolean(KEY_SEMANTIC_SEARCH, true),
            autoOrganizeOnSave = prefs.getBoolean(KEY_AUTO_ORGANIZE, true),
            agentModeEnabled = prefs.getBoolean(KEY_AGENT_MODE, true),
            agentGoogleSearchEnabled = prefs.getBoolean(KEY_AGENT_GOOGLE_SEARCH, true),
            agentAutoMemoryEnabled = prefs.getBoolean(KEY_AGENT_AUTO_MEMORY, true),
            agentShellEnabled = prefs.getBoolean(KEY_AGENT_SHELL, false),
            mcpServersJson = prefs.getString(KEY_MCP_SERVERS_JSON, "[]").orEmpty().ifBlank { "[]" },
            persona = persona,
            biometricLockEnabled = prefs.getBoolean(KEY_BIOMETRIC_LOCK, false),
            dailyBriefEnabled = prefs.getBoolean(KEY_DAILY_BRIEF_ENABLED, false),
            dailyBriefHour = prefs.getInt(KEY_DAILY_BRIEF_HOUR, 8).coerceIn(0, 23),
            dailyBriefMinute = prefs.getInt(KEY_DAILY_BRIEF_MIN, 0).coerceIn(0, 59),
            floatingOrbEnabled = prefs.getBoolean(KEY_FLOATING_ORB_ENABLED, true),
            screenAgentVisionEnabled = prefs.getBoolean(KEY_SCREEN_AGENT_VISION, true),
            continuousOrbListening = prefs.getBoolean(KEY_CONTINUOUS_ORB_LISTENING, true)
        )
    }

    fun save(state: AppSettingsState) {
        prefs.edit()
            .putString(KEY_PROVIDER, state.providerType.id)
            .putString(KEY_GEMINI_API_KEY_ENC, KeystoreCipher.encrypt(state.geminiApiKey.trim()))
            .putString(KEY_GEMINI_MODEL, state.geminiModel.trim().ifBlank { AppSettingsState.DEFAULT_GEMINI_MODEL })
            .putString(KEY_OPENAI_BASE_URL, state.openAiBaseUrl.trim().ifBlank { AppSettingsState.DEFAULT_OPENAI_BASE_URL })
            .putString(KEY_OPENAI_API_KEY_ENC, KeystoreCipher.encrypt(state.openAiApiKey.trim()))
            .putString(KEY_OPENAI_MODEL, state.openAiModel.trim().ifBlank { AppSettingsState.DEFAULT_OPENAI_MODEL })
            .putBoolean(KEY_STRICT_MODE, state.strictModeDefault)
            .putString(KEY_ASSISTANT_NAME, state.assistantName.trim().ifBlank { "يزن" })
            .putString(KEY_CUSTOM_INSTRUCTIONS, state.customInstructions.trim())
            .putString(KEY_THEME, state.themeMode.name)
            .putBoolean(KEY_NIKO_ENABLED, state.nikoEnabled)
            .putString(KEY_USER_NAME, state.userName.trim())
            .putString(KEY_USER_BIO, state.userBio.trim())
            .putString(KEY_DEFAULT_DIALECT, state.defaultDialect.trim())
            .putString(KEY_STYLE_SAMPLES, state.communicationStyleSamples.trim())
            .putBoolean(KEY_NOTIF_CAPTURE, state.notifCaptureEnabled)
            .putStringSet(KEY_ALLOWED_NOTIF_PKGS, state.allowedNotifPackages)
            .putBoolean(KEY_ROOT_ENABLED, state.rootEnabled)
            .putString(KEY_ROOT_SCAN_PATH, state.rootScanPath.trim().ifBlank { "/sdcard/Download" })
            .putBoolean(KEY_VOICE_24H, state.alwaysOnVoiceEnabled)
            .putString(KEY_WAKE_WORDS, state.wakeWords.trim().ifBlank { "يا يزن, يزن, يا عقلي, عقلي" })
            .putBoolean(KEY_VOICE_AUTO_SPEAK, state.voiceAutoSpeakReply)
            .putBoolean(KEY_VOICE_BOOT, state.voiceStartOnBoot)
            .putString(KEY_VOICE_ENGINE, state.voiceEngine.id)
            .putString(KEY_GEMINI_TTS_VOICE, state.geminiTtsVoice.trim().ifBlank { AppSettingsState.DEFAULT_TTS_VOICE })
            .putString(KEY_GEMINI_TTS_STYLE, state.geminiTtsStyle.trim())
            .putBoolean(KEY_VOICE_FALLBACK_DEVICE, state.voiceFallbackToDevice)
            .putBoolean(KEY_SEMANTIC_SEARCH, state.semanticSearchEnabled)
            .putBoolean(KEY_AUTO_ORGANIZE, state.autoOrganizeOnSave)
            .putBoolean(KEY_AGENT_MODE, state.agentModeEnabled)
            .putBoolean(KEY_AGENT_GOOGLE_SEARCH, state.agentGoogleSearchEnabled)
            .putBoolean(KEY_AGENT_AUTO_MEMORY, state.agentAutoMemoryEnabled)
            .putBoolean(KEY_AGENT_SHELL, state.agentShellEnabled)
            .putString(KEY_MCP_SERVERS_JSON, state.mcpServersJson.ifBlank { "[]" })
            .putString(KEY_PERSONA, state.persona.id)
            .putBoolean(KEY_BIOMETRIC_LOCK, state.biometricLockEnabled)
            .putBoolean(KEY_DAILY_BRIEF_ENABLED, state.dailyBriefEnabled)
            .putInt(KEY_DAILY_BRIEF_HOUR, state.dailyBriefHour.coerceIn(0, 23))
            .putInt(KEY_DAILY_BRIEF_MIN, state.dailyBriefMinute.coerceIn(0, 59))
            .putBoolean(KEY_FLOATING_ORB_ENABLED, state.floatingOrbEnabled)
            .putBoolean(KEY_SCREEN_AGENT_VISION, state.screenAgentVisionEnabled)
            .putBoolean(KEY_CONTINUOUS_ORB_LISTENING, state.continuousOrbListening)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "alisalah_mind_prefs"
        private const val KEY_PROVIDER = "provider_type"
        private const val KEY_GEMINI_API_KEY_ENC = "gemini_api_key_enc"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_OPENAI_BASE_URL = "openai_base_url"
        private const val KEY_OPENAI_API_KEY_ENC = "openai_api_key_enc"
        private const val KEY_OPENAI_MODEL = "openai_model"
        private const val KEY_STRICT_MODE = "strict_mode_default"
        private const val KEY_ASSISTANT_NAME = "assistant_name"
        private const val KEY_CUSTOM_INSTRUCTIONS = "custom_instructions"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_NIKO_ENABLED = "niko_enabled"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_USER_BIO = "user_bio"
        private const val KEY_DEFAULT_DIALECT = "default_dialect"
        private const val KEY_STYLE_SAMPLES = "comm_style_samples"
        private const val KEY_NOTIF_CAPTURE = "notif_capture_enabled"
        private const val KEY_ALLOWED_NOTIF_PKGS = "allowed_notif_pkgs"
        private const val KEY_ROOT_ENABLED = "root_enabled"
        private const val KEY_ROOT_SCAN_PATH = "root_scan_path"
        private const val KEY_VOICE_24H = "voice_24h_enabled"
        private const val KEY_WAKE_WORDS = "voice_wake_words"
        private const val KEY_VOICE_AUTO_SPEAK = "voice_auto_speak"
        private const val KEY_VOICE_BOOT = "voice_start_on_boot"
        private const val KEY_VOICE_ENGINE = "voice_engine"
        private const val KEY_GEMINI_TTS_VOICE = "gemini_tts_voice"
        private const val KEY_GEMINI_TTS_STYLE = "gemini_tts_style"
        private const val KEY_VOICE_FALLBACK_DEVICE = "voice_fallback_device"
        private const val KEY_SEMANTIC_SEARCH = "semantic_search_enabled"
        private const val KEY_AUTO_ORGANIZE = "auto_organize_on_save"
        private const val KEY_AGENT_MODE = "agent_mode_enabled"
        private const val KEY_AGENT_GOOGLE_SEARCH = "agent_google_search"
        private const val KEY_AGENT_AUTO_MEMORY = "agent_auto_memory"
        private const val KEY_AGENT_SHELL = "agent_shell_enabled"
        private const val KEY_MCP_SERVERS_JSON = "mcp_servers_json"
        private const val KEY_PERSONA = "assistant_persona"
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock_enabled"
        private const val KEY_DAILY_BRIEF_ENABLED = "daily_brief_enabled"
        private const val KEY_DAILY_BRIEF_HOUR = "daily_brief_hour"
        private const val KEY_DAILY_BRIEF_MIN = "daily_brief_min"
        private const val KEY_FLOATING_ORB_ENABLED = "floating_orb_enabled"
        private const val KEY_SCREEN_AGENT_VISION = "screen_agent_vision_enabled"
        private const val KEY_CONTINUOUS_ORB_LISTENING = "continuous_orb_listening"
    }
}
