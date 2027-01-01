package com.alisalah.mind

import com.alisalah.mind.data.local.KnowledgeChunkEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.LocalRetriever
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRetrieverTest {

    private fun makeChunk(id: Long, title: String, content: String, type: SourceType = SourceType.NOTE) =
        KnowledgeChunkEntity(
            id = id,
            itemId = id,
            collectionId = 1L,
            chunkIndex = 0,
            title = title,
            content = content,
            normalizedContent = ArabicTextNormalizer.normalize(content),
            sourceType = type,
            tokenEstimate = content.length / 3
        )

    @Test
    fun retrievesRelevantArabicChunkWithDifferentHamzaAndPrefix() {
        val chunks = listOf(
            makeChunk(1, "أرقام هواتف العمل", "رقم المدير أحمد هو 777123456 والدوام من 8 صباحاً"),
            makeChunk(2, "وصفة القهوة", "يُغلى الماء مع البن والهيل لمدة خمس دقائق")
        )
        val results = LocalRetriever.retrieve("كم رقم احمد", chunks)
        assertTrue(results.isNotEmpty())
        assertEquals(1L, results.first().chunk.id)
    }

    @Test
    fun prioritizesFaqSlightlyOnTie() {
        val chunks = listOf(
            makeChunk(1, "سياسة الضمان", "مدة الضمان سنتان لجميع الأجهزة", SourceType.NOTE),
            makeChunk(2, "سياسة الضمان", "مدة الضمان سنتان لجميع الأجهزة", SourceType.FAQ)
        )
        val results = LocalRetriever.retrieve("مدة الضمان", chunks)
        assertEquals(2L, results.first().chunk.id)
    }

    @Test
    fun retrievesCompletePersonalChunksOnColloquialIdentityQuery() {
        val personalHome = makeChunk(1, "السكن الشخصي", "أسكن في حي الجامعة الجديد").copy(collectionId = 2L)
        val familyHome = makeChunk(2, "العائلة", "الأب يسكن في خط المطار الجديد").copy(collectionId = 2L)
        val unrelated = makeChunk(3, "كود", "إعدادات Gradle في المشروع").copy(collectionId = 1L)
        val results = LocalRetriever.retrieve(
            query = "وانا مين",
            chunks = listOf(unrelated, familyHome, personalHome),
            topK = 6,
            personalCollectionId = 2L
        )
        val ids = results.map { it.chunk.id }.toSet()
        assertTrue(ids.contains(1L))
        assertTrue(ids.contains(2L))
    }
}
