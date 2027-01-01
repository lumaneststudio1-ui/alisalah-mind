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

    @Test
    fun extractsGeminiTtsAudioFromUnaryAndSse() {
        val unary = """
            {"steps":[{"type":"model_output","content":[{"type":"audio","mime_type":"audio/wav","data":"UklGRg=="}]}]}
        """.trimIndent()
        assertEquals("UklGRg==", GeminiResponseParser.extractOutputAudioBase64(unary))

        val sseStart = """
            {"event_type":"step.start","step":{"type":"model_output","content":[{"type":"audio","data":"AAAA"}]}}
        """.trimIndent()
        val sseDelta = """
            {"event_type":"step.delta","delta":{"type":"audio","data":"BBBB"}}
        """.trimIndent()
        assertEquals("AAAA", GeminiResponseParser.extractGeminiSseAudioBase64("step.start", sseStart))
        assertEquals("BBBB", GeminiResponseParser.extractGeminiSseAudioBase64("step.delta", sseDelta))
    }

    @Test
    fun cleansMarkdownAndActionsForNaturalSpeech() {
        val raw = "**أهلاً** بك [مصدر 1، مصدر 2] https://example.com <niko_action>{\"type\":\"alarm\"}</niko_action> ```kotlin\nprintln()\n```"
        val clean = GeminiResponseParser.cleanTextForSpeech(raw)
        assertEquals("أهلاً بك مقطع برمجي.", clean)
    }

    @Test
    fun alignsOddPcmChunksAcrossBoundaries() {
        val (first, carry) = GeminiResponseParser.alignEvenPcmBytes(null, byteArrayOf(1, 2, 3))
        assertEquals(2, first.size)
        assertEquals(3.toByte(), carry)
        val (second, carry2) = GeminiResponseParser.alignEvenPcmBytes(carry, byteArrayOf(4, 5, 6))
        assertEquals(4, second.size)
        assertEquals(3.toByte(), second[0])
        assertEquals(6.toByte(), second[3])
        assertEquals(null, carry2)
    }

    @Test
    fun parsesMinimalWavHeaderAndSampleRate() {
        val header = ByteArray(44)
        "RIFF".toByteArray().copyInto(header, 0)
        "WAVE".toByteArray().copyInto(header, 8)
        "fmt ".toByteArray().copyInto(header, 12)
        header[16] = 16 // fmt chunk size LE
        // 24000 Hz = 0x00005DC0
        header[24] = 0xC0.toByte()
        header[25] = 0x5D.toByte()
        "data".toByteArray().copyInto(header, 36)
        header[40] = 4 // data size = 4 bytes
        val wav = header + byteArrayOf(10, 20, 30, 40)
        val (sr, pcm) = GeminiResponseParser.parseWavPcm(wav)
        assertEquals(24_000, sr)
        assertEquals(4, pcm.size)
        assertEquals(10.toByte(), pcm[0])
    }
}
