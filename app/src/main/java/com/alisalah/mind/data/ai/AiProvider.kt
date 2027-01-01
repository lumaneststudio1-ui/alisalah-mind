package com.alisalah.mind.data.ai

interface AiProvider {
    val providerId: String
    val displayNameAr: String
    val modelName: String

    suspend fun testConnection(): AiOutcome<String>

    suspend fun generateAnswer(request: AiAnswerRequest): AiOutcome<String>

    suspend fun extractFromImage(
        bytes: ByteArray,
        mimeType: String,
        hint: String? = null
    ): AiOutcome<ExtractionResult>

    suspend fun extractFromPdf(
        bytes: ByteArray,
        fileName: String
    ): AiOutcome<ExtractionResult>

    suspend fun transcribeAudio(
        bytes: ByteArray,
        mimeType: String,
        fileName: String
    ): AiOutcome<ExtractionResult>
}
