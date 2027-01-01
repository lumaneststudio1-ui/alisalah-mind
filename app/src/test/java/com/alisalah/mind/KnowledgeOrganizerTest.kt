package com.alisalah.mind

import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.KnowledgeItemEntity
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.DuplicateKind
import com.alisalah.mind.data.rag.KnowledgeOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeOrganizerTest {

    private val cols = listOf(
        CollectionEntity(1L, "عام", "عام", isDefault = true),
        CollectionEntity(2L, "شخصي", "بياناتك وتفاصيلك اليومية"),
        CollectionEntity(3L, "العمل", "مشاريع وعملاء وكود"),
        CollectionEntity(4L, "دراسة ومراجع", "كتب وملخصات وجامعة")
    )

    private fun item(
        id: Long,
        title: String,
        content: String,
        colId: Long = 1L,
        tags: String = "",
        pinned: Boolean = false,
        updatedAt: Long = id * 100L
    ) = KnowledgeItemEntity(
        id = id,
        collectionId = colId,
        title = title,
        content = content,
        normalizedContent = ArabicTextNormalizer.normalize("$title $content"),
        tags = tags,
        isPinned = pinned,
        charCount = content.length,
        updatedAt = updatedAt
    )

    @Test
    fun detectsExactAndNearDuplicatesAndKeepsPinnedOrLonger() {
        val older = item(1, "عنوان السكن", "أسكن في صنعاء حي الجامعة الجديد جوار سيتي مارت", tags = "سكن", pinned = true)
        val duplicate = item(2, "سكني", "اسكن في صنعاء حي الجامعه الجديد جوار سيتي مارت", tags = "عنوان", updatedAt = 5000L)
        val plan = KnowledgeOrganizer.buildOrganizationPlan(listOf(older, duplicate), cols)
        assertEquals(1, plan.duplicates.size)
        assertEquals(1L, plan.duplicates[0].keep.id)
        assertEquals(2L, plan.duplicates[0].drop.id)
        assertEquals(DuplicateKind.EXACT, plan.duplicates[0].kind)

        val merged = KnowledgeOrganizer.mergeItems(older, duplicate)
        assertTrue(merged.tags.contains("سكن"))
        assertTrue(merged.tags.contains("عنوان"))
        assertTrue(merged.isPinned)
    }

    @Test
    fun autoCategorizesUnsortedItemsIntoMatchingCollections() {
        val work = item(1, "بناء Gradle", "مشروع تطبيق Kotlin وتحديث APK عبر GitHub للعميل", colId = 1L)
        val personal = item(2, "العائلة", "أبي وأمي وأخي يسكنون في صنعاء وموعد الطبيب غداً", colId = 1L)
        val study = item(3, "ملخص مادة", "ملخص الفصل الأول من الكتاب الجامعي للاستعداد للامتحان", colId = 1L)

        assertEquals(3L, KnowledgeOrganizer.classifyCollectionId(work.title, work.content, "", cols))
        assertEquals(2L, KnowledgeOrganizer.classifyCollectionId(personal.title, personal.content, "", cols))
        assertEquals(4L, KnowledgeOrganizer.classifyCollectionId(study.title, study.content, "", cols))

        val plan = KnowledgeOrganizer.buildOrganizationPlan(listOf(work, personal, study), cols)
        assertEquals(3, plan.categoryMoves.size)
    }

    @Test
    fun parsesAiOrganizationJsonSafely() {
        val raw = """
            ها هو الترتيب:
            [{"itemId":10,"collectionId":3,"title":"بناء المشروع","tags":"كود,gradle"}]
        """.trimIndent()
        val parsed = KnowledgeOrganizer.parseAiOrganizationJson(raw, setOf(1L, 2L, 3L, 4L))
        assertEquals(1, parsed.size)
        assertEquals(10L, parsed[0].itemId)
        assertEquals(3L, parsed[0].collectionId)
        assertNotNull(parsed[0].suggestedTitle)
    }
}
