package com.alisalah.mind.data.ai

import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.ProviderType

object AiProviderFactory {
    fun createActive(settings: AppSettingsState): AiProvider {
        return when (settings.providerType) {
            ProviderType.GEMINI -> GeminiProvider(
                apiKey = settings.geminiApiKey,
                modelName = settings.geminiModel.ifBlank { AppSettingsState.DEFAULT_GEMINI_MODEL }
            )
            ProviderType.OPENAI_COMPATIBLE -> OpenAiCompatibleProvider(
                baseUrl = settings.openAiBaseUrl,
                apiKey = settings.openAiApiKey,
                modelName = settings.openAiModel.ifBlank { AppSettingsState.DEFAULT_OPENAI_MODEL }
            )
        }
    }

    /**
     * Multimodal ingestion (images / PDFs / audio) always uses Gemini when a Gemini key is available,
     * even if the user switched chat to an OpenAI-compatible provider.
     */
    fun createMultimodal(settings: AppSettingsState): AiProvider? {
        if (settings.geminiApiKey.isBlank()) return null
        return GeminiProvider(
            apiKey = settings.geminiApiKey,
            modelName = settings.geminiModel.ifBlank { AppSettingsState.DEFAULT_GEMINI_MODEL }
        )
    }
}
