package com.alisalah.mind

import com.alisalah.mind.data.rag.TextChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {

    @Test
    fun keepsShortTextAsSingleChunk() {
        val chunks = TextChunker.chunk("معلومة قصيرة جداً للاختبار")
        assertEquals(1, chunks.size)
        assertEquals(0, chunks[0].index)
    }

    @Test
    fun splitsLongTextWithOverlap() {
        val paragraph = "هذا نص طويل لاختبار تقسيم الفقرات داخل قاعدة المعرفة الشخصية بحيث يحافظ على السياق بين المقاطع."
        val longText = (1..25).joinToString("\n\n") { "فقرة $it: $paragraph" }
        val chunks = TextChunker.chunk(longText, maxChars = 400, overlapChars = 80)
        assertTrue("Expected multiple chunks", chunks.size >= 4)
        assertTrue(chunks.all { it.normalizedContent.isNotEmpty() && it.tokenEstimate > 0 })
    }
}
