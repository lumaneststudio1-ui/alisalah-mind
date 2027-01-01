package com.alisalah.mind.data.ai

interface AiProvider {
    val providerId: String
    val displayNameAr: String
    val modelName: String

    suspend fun testConnection(): AiOutcome<String>

    suspend fun generateAnswer(request: AiAnswerRequest): AiOutcome<String>

    /**
     * Streams answer text incrementally via [onDelta]. Default falls back to non-streaming [generateAnswer].
     */
    suspend fun streamAnswer(
        request: AiAnswerRequest,
        onDelta: (String) -> Unit
    ): AiOutcome<String> {
        return when (val res = generateAnswer(request)) {
            is AiOutcome.Success -> {
                onDelta(res.value)
                res
            }
            is AiOutcome.Error -> res
        }
    }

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
