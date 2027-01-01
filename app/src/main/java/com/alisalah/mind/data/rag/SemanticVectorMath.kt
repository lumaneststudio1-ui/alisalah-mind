package com.alisalah.mind.data.rag

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object SemanticVectorMath {
    const val EMBEDDING_MODEL_ID = "gemini-embedding-001"
    const val EMBEDDING_DIM = 768
    const val EMBEDDING_STORAGE_KEY = "$EMBEDDING_MODEL_ID:$EMBEDDING_DIM"

    fun normalizeL2(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vector) sumSq += (v.toDouble() * v.toDouble())
        val norm = sqrt(sumSq)
        if (norm <= 1e-12) return vector.copyOf()
        val out = FloatArray(vector.size)
        for (i in vector.indices) {
            out[i] = (vector[i] / norm).toFloat()
        }
        return out
    }

    fun dotProduct(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var sum = 0.0
        for (i in a.indices) {
            sum += a[i].toDouble() * b[i].toDouble()
        }
        return sum
    }

    fun encodeFloatsLittleEndian(vector: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) buf.putFloat(v)
        return buf.array()
    }

    fun decodeFloatsLittleEndian(blob: ByteArray?, expectedDim: Int = EMBEDDING_DIM): FloatArray? {
        if (blob == null || blob.isEmpty() || blob.size % 4 != 0) return null
        val count = blob.size / 4
        if (expectedDim > 0 && count != expectedDim) return null
        val buf = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(count)
        for (i in 0 until count) out[i] = buf.float
        return out
    }

    /**
     * Merges BM25 keyword results and vector semantic results using Reciprocal Rank Fusion (RRF),
     * preserving guaranteed pinned/personal identity chunks at the front when provided.
     */
    fun fuseWithRrf(
        bm25: List<RetrievedChunk>,
        semantic: List<RetrievedChunk>,
        guaranteedFirst: List<RetrievedChunk> = emptyList(),
        topK: Int = 6,
        rrfK: Double = 20.0
    ): List<RetrievedChunk> {
        val scores = LinkedHashMap<Long, Double>()
        val byId = LinkedHashMap<Long, RetrievedChunk>()

        bm25.forEachIndexed { idx, r ->
            val id = r.chunk.id
            byId.putIfAbsent(id, r)
            scores[id] = (scores[id] ?: 0.0) + (1.0 / (rrfK + idx + 1))
        }
        semantic.forEachIndexed { idx, r ->
            val id = r.chunk.id
            byId.putIfAbsent(id, r)
            // Slightly weight semantic hits well so paraphrases surface reliably
            scores[id] = (scores[id] ?: 0.0) + (1.1 / (rrfK + idx + 1))
        }

        val result = mutableListOf<RetrievedChunk>()
        val seen = HashSet<Long>()

        for (g in guaranteedFirst) {
            if (result.size >= topK) break
            if (seen.add(g.chunk.id)) result.add(g)
        }

        val ranked = scores.entries
            .sortedByDescending { it.value }
            .mapNotNull { entry ->
                val item = byId[entry.key] ?: return@mapNotNull null
                item.copy(score = entry.value)
            }

        for (r in ranked) {
            if (result.size >= topK) break
            if (seen.add(r.chunk.id)) result.add(r)
        }
        return result
    }
}
