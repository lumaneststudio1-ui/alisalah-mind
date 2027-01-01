package com.alisalah.mind.data.ai

sealed class AiOutcome<out T> {
    data class Success<T>(val value: T) : AiOutcome<T>()
    data class Error(val messageAr: String) : AiOutcome<Nothing>()
}

enum class AttachmentKind {
    IMAGE,
    PDF,
    AUDIO,
    TEXT_DOC
}

data class InlineAttachment(
    val displayName: String,
    val mimeType: String,
    val kind: AttachmentKind,
    val bytes: ByteArray? = null,
    val extractedText: String? = null
)

data class AiAnswerRequest(
    val systemInstruction: String,
    val userPrompt: String,
    val attachments: List<InlineAttachment> = emptyList()
)

data class ExtractionResult(
    val extractedText: String,
    val suggestedTitle: String? = null,
    val summary: String? = null
)
