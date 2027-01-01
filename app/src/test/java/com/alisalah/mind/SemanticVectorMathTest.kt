package com.alisalah.mind

import com.alisalah.mind.data.local.KnowledgeChunkEntity
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.rag.RetrievedChunk
import com.alisalah.mind.data.rag.SemanticVectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVectorMathTest {

    private fun chunk(id: Long) = KnowledgeChunkEntity(
        id = id,
        itemId = id,
        collectionId = 1L,
        chunkIndex = 0,
        title = "T$id",
        content = "C$id",
        normalizedContent = "c$id",
        sourceType = SourceType.NOTE,
        tokenEstimate = 2
    )

    @Test
    fun normalizesAndComputesCosineViaDotProduct() {
        val a = SemanticVectorMath.normalizeL2(floatArrayOf(3f, 4f))
        val b = SemanticVectorMath.normalizeL2(floatArrayOf(6f, 8f))
        assertEquals(1.0, SemanticVectorMath.dotProduct(a, b), 1e-5)
    }

    @Test
    fun encodesAndDecodesLittleEndianFloats() {
        val vec = floatArrayOf(0.25f, -0.5f, 1.0f, 0.75f)
        val blob = SemanticVectorMath.encodeFloatsLittleEndian(vec)
        val decoded = SemanticVectorMath.decodeFloatsLittleEndian(blob, expectedDim = 4)
        assertNotNull(decoded)
        assertEquals(4, decoded!!.size)
        assertEquals(-0.5f, decoded[1], 1e-6f)
        assertEquals(0.75f, decoded[3], 1e-6f)
    }

    @Test
    fun fusesBm25AndSemanticWithRrfKeepingGuaranteedFirst() {
        val guaranteed = listOf(RetrievedChunk(chunk(99), 10.0, 1))
        val bm25 = listOf(
            RetrievedChunk(chunk(1), 5.0, 2),
            RetrievedChunk(chunk(2), 3.0, 1)
        )
        val semantic = listOf(
            RetrievedChunk(chunk(3), 0.91, 0),
            RetrievedChunk(chunk(1), 0.85, 0)
        )
        val fused = SemanticVectorMath.fuseWithRrf(
            bm25 = bm25,
            semantic = semantic,
            guaranteedFirst = guaranteed,
            topK = 4
        )
        assertEquals(99L, fused[0].chunk.id)
        assertEquals(1L, fused[1].chunk.id) // present in both lists -> highest fused rank
        assertTrue(fused.map { it.chunk.id }.contains(3L))
    }
}
