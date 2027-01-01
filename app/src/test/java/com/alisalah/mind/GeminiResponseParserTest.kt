package com.alisalah.mind

import com.alisalah.mind.data.ai.GeminiResponseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiResponseParserTest {

    @Test
    fun extractsModelOutputFromStepsSchema() {
        val json = """
            {
              "id": "int_123",
              "steps": [
                {"type": "thought", "signature": "abc"},
                {
                  "type": "model_output",
                  "content": [
                    {"type": "text", "text": "مرحباً "},
                    {"type": "text", "text": "بك [مصدر 1]"}
                  ]
                }
              ]
            }
        """.trimIndent()
        assertEquals("مرحباً بك [مصدر 1]", GeminiResponseParser.extractOutputText(json))
    }

    @Test
    fun extractsOpenAiChoiceContent() {
        val json = """{"choices":[{"message":{"role":"assistant","content":"تم بنجاح"}}]}"""
        assertEquals("تم بنجاح", GeminiResponseParser.extractOpenAiText(json))
    }

    @Test
    fun parsesStructuredArabicExtractionBlock() {
        val raw = """
            العنوان: فاتورة كهرباء يناير
            الملخص: فاتورة بقيمة 12500 ريال
            النص:
            المبلغ المستحق: 12500 ريال
            تاريخ الاستحقاق: 2027-01-20
        """.trimIndent()
        val parsed = GeminiResponseParser.parseExtractedBlock(raw)
        assertEquals("فاتورة كهرباء يناير", parsed.suggestedTitle)
        assertEquals("فاتورة بقيمة 12500 ريال", parsed.summary)
        assertTrue(parsed.extractedText.contains("12500 ريال"))
    }

    @Test
    fun extractsGeminiSseFromStepStartAndStepDelta() {
        val startJson = """
            {"index":1,"step":{"type":"model_output","content":[{"type":"text","text":"أهلاً "}]},"event_type":"step.start"}
        """.trimIndent()
        val deltaJson = """
            {"index":1,"delta":{"type":"text","text":"وسهلاً"},"event_type":"step.delta"}
        """.trimIndent()
        assertEquals("أهلاً ", GeminiResponseParser.extractGeminiSseDelta("step.start", startJson))
        assertEquals("وسهلاً", GeminiResponseParser.extractGeminiSseDelta("step.delta", deltaJson))
    }

    @Test
    fun extractsOpenAiSseDelta() {
        val line = """{"choices":[{"delta":{"content":"كلمة"}}]}"""
        assertEquals("كلمة", GeminiResponseParser.extractOpenAiSseDelta(line))
        assertEquals(null, GeminiResponseParser.extractOpenAiSseDelta("[DONE]"))
    }
}
