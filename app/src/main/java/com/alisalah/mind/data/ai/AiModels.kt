package com.alisalah.mind.data.ai

sealed class AiOutcome<out T> {
    data class Success<T>(val value: T) : AiOutcome<T>()
    data class Error(val messageAr: String) : AiOutcome<Nothing>()
}

data class AiAnswerRequest(
    val systemInstruction: String,
    val userPrompt: String
)

data class ExtractionResult(
    val extractedText: String,
    val suggestedTitle: String? = null,
    val summary: String? = null
)
