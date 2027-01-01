package com.alisalah.mind.data.rag

import com.alisalah.mind.data.local.KnowledgeChunkEntity
import com.alisalah.mind.data.local.SourceType
import kotlin.math.ln

data class RetrievedChunk(
    val chunk: KnowledgeChunkEntity,
    val score: Double,
    val matchedTerms: Int
)

object LocalRetriever {

    fun retrieve(
        query: String,
        chunks: List<KnowledgeChunkEntity>,
        topK: Int = 6,
        minScore: Double = 0.25,
        pinnedItemIds: Set<Long> = emptySet(),
        personalCollectionId: Long? = null
    ): List<RetrievedChunk> {
        if (chunks.isEmpty()) return emptyList()
        val normQuery = ArabicTextNormalizer.normalize(query)
        if (normQuery.isEmpty()) return emptyList()

        val identityMode = ArabicTextNormalizer.isIdentityQuery(query)
        val effectiveTopK = if (identityMode) maxOf(topK, 10) else topK

        val pinnedAndPersonal = if (identityMode && (pinnedItemIds.isNotEmpty() || personalCollectionId != null)) {
            chunks
                .filter { c ->
                    c.itemId in pinnedItemIds ||
                        (personalCollectionId != null && c.collectionId == personalCollectionId)
                }
                .sortedWith(
                    compareByDescending<KnowledgeChunkEntity> { it.itemId in pinnedItemIds }
                        .thenBy { it.itemId }
                        .thenBy { it.chunkIndex }
                )
                .take(effectiveTopK)
                .map { c ->
                    RetrievedChunk(
                        chunk = c,
                        score = if (c.itemId in pinnedItemIds) 10.0 else 8.0,
                        matchedTerms = 1
                    )
                }
        } else emptyList()

        val queryTokens = ArabicTextNormalizer.tokenize(query, removeStopWords = true)
            .ifEmpty { ArabicTextNormalizer.tokenize(query, removeStopWords = false) }
        if (queryTokens.isEmpty()) return pinnedAndPersonal.take(effectiveTopK)

        val termStems = queryTokens.map { it to ArabicTextNormalizer.stemVariant(it) }
        val totalDocs = chunks.size.toDouble()

        // Tokenize each chunk once (also include normalized title for high-precision recall)
        val docs = chunks.map { chunk ->
            val normTitle = ArabicTextNormalizer.normalize(chunk.title)
            val titleTokens = normTitle.split(' ').filter { it.length >= 2 }
            val bodyTokens = chunk.normalizedContent.split(' ').filter { it.length >= 2 }
            val stemCounts = HashMap<String, Int>()
            val exactCounts = HashMap<String, Int>()
            val titleStems = HashSet<String>()

            for (t in titleTokens) {
                titleStems.add(t)
                titleStems.add(ArabicTextNormalizer.stemVariant(t))
            }
            for (t in bodyTokens) {
                exactCounts[t] = (exactCounts[t] ?: 0) + 1
                val s = ArabicTextNormalizer.stemVariant(t)
                stemCounts[s] = (stemCounts[s] ?: 0) + 1
            }
            IndexedDoc(chunk, normTitle, titleStems, exactCounts, stemCounts, bodyTokens.size.coerceAtLeast(1))
        }

        // Document frequency per query stem for IDF weighting
        val docFreq = HashMap<String, Int>()
        for ((orig, stem) in termStems.distinctBy { it.second }) {
            val df = docs.count { d ->
                d.exactCounts.containsKey(orig) || d.stemCounts.containsKey(stem) ||
                    d.titleStems.contains(orig) || d.titleStems.contains(stem)
            }
            docFreq[stem] = df
        }

        val avgLen = docs.map { it.length }.average().coerceAtLeast(1.0)
        val k1 = 1.4
        val b = 0.72

        val scored = mutableListOf<RetrievedChunk>()

        for (doc in docs) {
            var bm25 = 0.0
            var matched = 0
            var titleHits = 0

            for ((orig, stem) in termStems) {
                val exactTf = doc.exactCounts[orig] ?: 0
                val stemTf = doc.stemCounts[stem] ?: 0
                val tf = maxOf(exactTf.toDouble(), stemTf * 0.85)
                val inTitle = doc.titleStems.contains(orig) || doc.titleStems.contains(stem)

                if (tf > 0.0 || inTitle) {
                    matched++
                    val df = (docFreq[stem] ?: 0).toDouble()
                    val idf = ln(1.0 + (totalDocs - df + 0.5) / (df + 0.5))
                    val normFactor = tf * (k1 + 1.0) / (tf + k1 * (1.0 - b + b * (doc.length / avgLen)))
                    bm25 += idf * normFactor
                    if (inTitle) {
                        titleHits++
                        bm25 += idf * 0.9
                    }
                }
            }

            if (matched == 0) {
                // Substring partial match fallback for compound words or short queries
                val subHits = queryTokens.count { t ->
                    t.length >= 3 && (doc.chunk.normalizedContent.contains(t) || doc.normTitle.contains(t))
                }
                if (subHits == 0) continue
                bm25 = subHits * 0.45
                matched = subHits
            }

            // Phrase match boost
            if (normQuery.length >= 5 && doc.chunk.normalizedContent.contains(normQuery)) {
                bm25 += 2.2
            }
            if (normQuery.length >= 4 && doc.normTitle.contains(normQuery)) {
                bm25 += 3.0
            }

            // Coverage boost (reward chunks matching higher ratio of query terms)
            val coverage = matched.toDouble() / queryTokens.size.toDouble()
            bm25 *= (0.7 + 0.6 * coverage)

            // FAQ pairs are direct curated knowledge — slight priority boost
            if (doc.chunk.sourceType == SourceType.FAQ) {
                bm25 *= 1.15
            }

            if (titleHits > 0 && coverage >= 0.5) {
                bm25 += 0.35
            }

            if (bm25 >= minScore) {
                scored.add(RetrievedChunk(chunk = doc.chunk, score = bm25, matchedTerms = matched))
            }
        }

        val bm25Ranked = scored
            .sortedWith(compareByDescending<RetrievedChunk> { it.score }.thenByDescending { it.matchedTerms })

        if (pinnedAndPersonal.isEmpty()) {
            return bm25Ranked.take(effectiveTopK)
        }

        val seenIds = HashSet<Long>()
        val merged = mutableListOf<RetrievedChunk>()
        for (r in pinnedAndPersonal) {
            if (seenIds.add(r.chunk.id)) merged.add(r)
        }
        for (r in bm25Ranked) {
            if (merged.size >= effectiveTopK) break
            if (seenIds.add(r.chunk.id)) merged.add(r)
        }
        return merged.take(effectiveTopK)
    }

    private data class IndexedDoc(
        val chunk: KnowledgeChunkEntity,
        val normTitle: String,
        val titleStems: Set<String>,
        val exactCounts: Map<String, Int>,
        val stemCounts: Map<String, Int>,
        val length: Int
    )
}
