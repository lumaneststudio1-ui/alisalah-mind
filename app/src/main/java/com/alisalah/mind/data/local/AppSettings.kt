package com.alisalah.mind.data.local

import android.content.Context
import android.content.SharedPreferences

enum class ThemeMode(val labelAr: String) {
    SYSTEM("تلقائي (حسب النظام)"),
    DARK("داكن AMOLED"),
    LIGHT("فاتح One UI")
}

enum class ProviderType(val id: String, val labelAr: String) {
    GEMINI("gemini", "Gemini API"),
    OPENAI_COMPATIBLE("openai_compat", "OpenRouter / OpenAI / محلي")
}

data class AppSettingsState(
    val providerType: ProviderType = ProviderType.GEMINI,
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val openAiBaseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val openAiApiKey: String = "",
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    val strictModeDefault: Boolean = true,
    val assistantName: String = "عقلي",
    val customInstructions: String = "",
    val themeMode: ThemeMode = ThemeMode.DARK
) {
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

        val RECOMMENDED_GEMINI_MODELS = listOf(
            "gemini-3.5-flash-lite" to "سريع واقتصادي (موصى به)",
            "gemini-3.8-flash" to "ذكي ومتوازن للمهام المعقدة",
            "gemini-3.1-flash-lite" to "الأخف والأسرع"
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

        val geminiEnc = prefs.getString(KEY_GEMINI_API_KEY_ENC, "").orEmpty()
        val openAiEnc = prefs.getString(KEY_OPENAI_API_KEY_ENC, "").orEmpty()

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
            assistantName = prefs.getString(KEY_ASSISTANT_NAME, "عقلي").orEmpty().ifBlank { "عقلي" },
            customInstructions = prefs.getString(KEY_CUSTOM_INSTRUCTIONS, "").orEmpty(),
            themeMode = theme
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
            .putString(KEY_ASSISTANT_NAME, state.assistantName.trim().ifBlank { "عقلي" })
            .putString(KEY_CUSTOM_INSTRUCTIONS, state.customInstructions.trim())
            .putString(KEY_THEME, state.themeMode.name)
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
    }
}
