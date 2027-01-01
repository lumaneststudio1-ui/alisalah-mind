package com.alisalah.mind

import com.alisalah.mind.data.local.CitedSource
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.rag.RagPromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RagPromptBuilderTest {

    @Test
    fun strictSystemInstructionForbidsHallucination() {
        val sys = RagPromptBuilder.buildSystemInstruction("عقلي", strictMode = true, customInstructions = "اختصر")
        assertTrue(sys.contains("حصرياً"))
        assertTrue(sys.contains("غير موجود في معلوماتك المحفوظة"))
        assertTrue(sys.contains("اختصر"))
    }

    @Test
    fun roundTripsCitedSourcesJson() {
        val list = listOf(
            CitedSource(1, 42L, "ملاحظة مهمة", SourceType.FAQ, "نص مختصر", 3.5)
        )
        val json = RagPromptBuilder.serializeSources(list)
        val decoded = RagPromptBuilder.deserializeSources(json)
        assertEquals(1, decoded.size)
        assertEquals(42L, decoded[0].itemId)
        assertEquals(SourceType.FAQ, decoded[0].sourceType)
        assertEquals("ملاحظة مهمة", decoded[0].title)
    }

    @Test
    fun stripsSingleAndGroupedSourceMarkersCleanly() {
        val raw = "أنا «يزن»، مساعدك الشخصي يا علي [مصدر 1، مصدر 2].\nوتفصيل إضافي [مصدر 3, 4] هنا [مصدر 5]."
        val cleaned = RagPromptBuilder.stripSourceMarkers(raw)
        assertEquals("أنا «يزن»، مساعدك الشخصي يا علي.\nوتفصيل إضافي هنا.", cleaned)
    }

    @Test
    fun systemInstructionForbidsInlineSourceMarkers() {
        val strict = RagPromptBuilder.buildSystemInstruction("يزن", strictMode = true, customInstructions = "")
        val hybrid = RagPromptBuilder.buildSystemInstruction("يزن", strictMode = false, customInstructions = "")
        assertTrue(strict.contains("لا تكتب"))
        assertTrue(hybrid.contains("لا تكتب"))
    }
}
