package com.alisalah.mind

import com.alisalah.mind.data.rag.ArabicTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArabicTextNormalizerTest {

    @Test
    fun normalizesArabicVariantsAndDiacritics() {
        val raw = "إِبْرَاهِيمُ — أَحْمَدُ، شَرِكَةُ الْمُسْتَقْبَلِ ١٢٣!"
        val norm = ArabicTextNormalizer.normalize(raw)
        assertEquals("ابراهيم احمد شركه المستقبل 123", norm)
    }

    @Test
    fun stripsCommonPrefixesInStemVariant() {
        assertEquals("مستقبل", ArabicTextNormalizer.stemVariant("والمستقبل"))
        assertEquals("كتاب", ArabicTextNormalizer.stemVariant("الكتاب"))
        assertEquals("مدرسه", ArabicTextNormalizer.stemVariant("بالمدرسه"))
        assertEquals("بيت", ArabicTextNormalizer.stemVariant("بيت"))
    }

    @Test
    fun tokenizesAndRemovesStopWords() {
        val tokens = ArabicTextNormalizer.tokenize("ما هي مواعيد العمل في الشركة؟")
        assertTrue(tokens.contains("مواعيد"))
        assertTrue(tokens.contains("العمل"))
        assertTrue(tokens.contains("الشركه"))
    }
}
