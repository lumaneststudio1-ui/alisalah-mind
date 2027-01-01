package com.alisalah.mind.data.rag

import com.alisalah.mind.data.local.CollectionEntity
import com.alisalah.mind.data.local.KnowledgeItemEntity
import org.json.JSONArray

enum class DuplicateKind { EXACT, CONTAINED, NEAR_DUPLICATE, SEMANTIC }

data class DuplicateGroupMatch(
    val keep: KnowledgeItemEntity,
    val drop: KnowledgeItemEntity,
    val kind: DuplicateKind,
    val similarity: Double
)

data class CategorySuggestion(
    val item: KnowledgeItemEntity,
    val targetCollectionId: Long,
    val targetCollectionName: String
)

data class VaultOrganizationPlan(
    val duplicates: List<DuplicateGroupMatch>,
    val categoryMoves: List<CategorySuggestion>
) {
    val isEmpty: Boolean get() = duplicates.isEmpty() && categoryMoves.isEmpty()
}

data class AiOrganizationDecision(
    val itemId: Long,
    val collectionId: Long?,
    val suggestedTitle: String?,
    val suggestedTags: String?
)

object KnowledgeOrganizer {

    private val PERSONAL_KEYWORDS = listOf(
        "اسمي", "سكن", "اسكن", "عنواني", "عنوان", "عائل", "ابي", "امي", "زوجت",
        "اخي", "اختي", "جدت", "ميلاد", "هاتف", "رقمي", "هواي", "شخصيت", "صحت",
        "موعد", "تذكير", "طبيب", "دواء", "بطاق", "جواز", "ملفي", "سيرتي", "شخصي", "يومي"
    )

    private val WORK_KEYWORDS = listOf(
        "مشروع", "عميل", "عملاء", "فاتور", "مبيع", "راتب", "محاسب", "شرك",
        "متجر", "تطبيق", "كود", "برمج", "gradle", "kotlin", "flutter", "api",
        "github", "سيرفر", "عمول", "اجتماع", "مهام", "مهمه", "سعر", "حسابات",
        "عقد", "موظف", "توقيع", "keystore", "apk", "build"
    )

    private val STUDY_KEYWORDS = listOf(
        "كتاب", "ملخص", "درس", "محاضر", "جامع", "بحث", "مقال", "اختبار",
        "امتحان", "ماده", "فصل", "تعريف", "قاعده", "مرجع", "شرح", "دوره",
        "كورس", "pdf", "قانون", "نظريه", "دراسه", "تعلم"
    )

    fun extractCanonicalBody(itemTitle: String, itemContent: String): String {
        return ArabicTextNormalizer.normalize(itemContent.ifBlank { itemTitle })
    }

    fun jaccardSimilarity(tokensA: Set<String>, tokensB: Set<String>): Double {
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        var intersection = 0
        for (t in tokensA) if (t in tokensB) intersection++
        val union = tokensA.size + tokensB.size - intersection
        return if (union <= 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    fun matchDuplicatePair(
        aNorm: String,
        aTokens: Set<String>,
        bNorm: String,
        bTokens: Set<String>,
        semanticCosine: Double? = null
    ): Pair<DuplicateKind, Double>? {
        if (aNorm.isEmpty() || bNorm.isEmpty()) return null
        if (aNorm == bNorm) return DuplicateKind.EXACT to 1.0

        val shorter = if (aNorm.length <= bNorm.length) aNorm else bNorm
        val longer = if (aNorm.length > bNorm.length) aNorm else bNorm
        val jaccard = jaccardSimilarity(aTokens, bTokens)

        if (shorter.length >= 25 && longer.contains(shorter) && jaccard >= 0.72) {
            return DuplicateKind.CONTAINED to maxOf(jaccard, shorter.length.toDouble() / longer.length.toDouble())
        }
        if (aTokens.size >= 5 && bTokens.size >= 5 && jaccard >= 0.84) {
            return DuplicateKind.NEAR_DUPLICATE to jaccard
        }
        if (semanticCosine != null && semanticCosine >= 0.93 && minOf(aTokens.size, bTokens.size) >= 4) {
            return DuplicateKind.SEMANTIC to semanticCosine
        }
        return null
    }

    fun pickKeeper(a: KnowledgeItemEntity, b: KnowledgeItemEntity): Pair<KnowledgeItemEntity, KnowledgeItemEntity> {
        return when {
            a.isPinned != b.isPinned -> if (a.isPinned) a to b else b to a
            a.content.length != b.content.length -> if (a.content.length >= b.content.length) a to b else b to a
            else -> if (a.updatedAt >= b.updatedAt) a to b else b to a
        }
    }

    fun mergeItems(keep: KnowledgeItemEntity, drop: KnowledgeItemEntity): KnowledgeItemEntity {
        val mergedTags = (keep.tags.split(',', '،') + drop.tags.split(',', '،'))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { ArabicTextNormalizer.normalize(it) }
            .joinToString(", ")
        val mergedCol = if (keep.collectionId == 1L && drop.collectionId != 1L) {
            drop.collectionId
        } else keep.collectionId
        val mergedSummary = keep.summary.ifBlank { drop.summary }
        return keep.copy(
            collectionId = mergedCol,
            tags = mergedTags,
            summary = mergedSummary,
            isPinned = keep.isPinned || drop.isPinned,
            updatedAt = maxOf(keep.updatedAt, drop.updatedAt)
        )
    }

    fun findDuplicateMatchForNewText(
        title: String,
        content: String,
        existingItems: List<KnowledgeItemEntity>
    ): Pair<KnowledgeItemEntity, DuplicateKind>? {
        val newNorm = extractCanonicalBody(title, content)
        val newTokens = ArabicTextNormalizer.tokenize(content.ifBlank { title }, removeStopWords = true).toSet()
        var best: Pair<KnowledgeItemEntity, Pair<DuplicateKind, Double>>? = null
        for (item in existingItems) {
            if (item.content.isBlank() && content.isNotBlank()) continue
            val itemNorm = extractCanonicalBody(item.title, item.content)
            val itemTokens = ArabicTextNormalizer.tokenize(item.content.ifBlank { item.title }, removeStopWords = true).toSet()
            val match = matchDuplicatePair(newNorm, newTokens, itemNorm, itemTokens) ?: continue
            if (best == null || match.second > best.second.second) {
                best = item to match
            }
        }
        return best?.let { it.first to it.second.first }
    }

    fun classifyCollectionId(
        title: String,
        content: String,
        tags: String,
        collections: List<CollectionEntity>,
        fallbackCollectionId: Long = 1L
    ): Long {
        if (collections.isEmpty()) return fallbackCollectionId
        val norm = ArabicTextNormalizer.normalize("$title $tags $content").take(2500)
        if (norm.isEmpty()) return fallbackCollectionId

        var bestColId = fallbackCollectionId
        var bestScore = 0

        for (col in collections) {
            if (col.isDefault || col.id == 1L) continue
            val colNameNorm = ArabicTextNormalizer.normalize(col.name)
            val colDescNorm = ArabicTextNormalizer.normalize(col.description)
            var score = 0

            val presetKeywords = when {
                colNameNorm.contains("شخص") || colNameNorm.contains("عائل") || colNameNorm.contains("حيات") -> PERSONAL_KEYWORDS
                colNameNorm.contains("عمل") || colNameNorm.contains("مشروع") || colNameNorm.contains("مشاريع") || colNameNorm.contains("شغل") -> WORK_KEYWORDS
                colNameNorm.contains("دراس") || colNameNorm.contains("مرجع") || colNameNorm.contains("مراجع") || colNameNorm.contains("كتب") -> STUDY_KEYWORDS
                else -> emptyList()
            }

            for (kw in presetKeywords) {
                if (norm.contains(kw)) score += 2
            }
            // Custom collection keywords from its own name/description
            val customTokens = ArabicTextNormalizer.tokenize("$colNameNorm $colDescNorm", removeStopWords = true)
            for (t in customTokens) {
                if (t.length >= 3 && norm.contains(t)) score += 2
            }

            if (score > bestScore && score >= 2) {
                bestScore = score
                bestColId = col.id
            }
        }
        return bestColId
    }

    fun buildOrganizationPlan(
        items: List<KnowledgeItemEntity>,
        collections: List<CollectionEntity>,
        itemEmbeddings: Map<Long, FloatArray> = emptyMap()
    ): VaultOrganizationPlan {
        val candidates = items.filter { it.content.isNotBlank() || it.title.isNotBlank() }
        val norms = candidates.associate { it.id to extractCanonicalBody(it.title, it.content) }
        val tokenSets = candidates.associate {
            it.id to ArabicTextNormalizer.tokenize(it.content.ifBlank { it.title }, removeStopWords = true).toSet()
        }

        val droppedIds = HashSet<Long>()
        val duplicates = mutableListOf<DuplicateGroupMatch>()

        for (i in candidates.indices) {
            val a = candidates[i]
            if (a.id in droppedIds) continue
            for (j in i + 1 until candidates.size) {
                val b = candidates[j]
                if (b.id in droppedIds) continue
                val vecA = itemEmbeddings[a.id]
                val vecB = itemEmbeddings[b.id]
                val sim = if (vecA != null && vecB != null) SemanticVectorMath.dotProduct(vecA, vecB) else null
                val match = matchDuplicatePair(
                    norms[a.id].orEmpty(),
                    tokenSets[a.id].orEmpty(),
                    norms[b.id].orEmpty(),
                    tokenSets[b.id].orEmpty(),
                    semanticCosine = sim
                ) ?: continue
                val (keep, drop) = pickKeeper(a, b)
                droppedIds.add(drop.id)
                duplicates.add(DuplicateGroupMatch(keep, drop, match.first, match.second))
                if (keep.id == b.id) break // a was dropped
            }
        }

        val colMap = collections.associateBy { it.id }
        val moves = mutableListOf<CategorySuggestion>()
        for (item in candidates) {
            if (item.id in droppedIds) continue
            if (item.collectionId != 1L) continue // only auto-sort unsorted items in default «عام»
            val targetId = classifyCollectionId(item.title, item.content, item.tags, collections, fallbackCollectionId = 1L)
            if (targetId != item.collectionId) {
                val targetName = colMap[targetId]?.name ?: continue
                moves.add(CategorySuggestion(item, targetId, targetName))
            }
        }
        return VaultOrganizationPlan(duplicates, moves)
    }

    fun parseAiOrganizationJson(raw: String, validCollectionIds: Set<Long>): List<AiOrganizationDecision> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val arr = runCatching { JSONArray(raw.substring(start, end + 1)) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val itemId = obj.optLong("itemId", -1L)
                if (itemId <= 0L) continue
                val colId = obj.optLong("collectionId", -1L).takeIf { it in validCollectionIds }
                val title = obj.optString("title", "").trim().takeIf { it.isNotBlank() }?.take(80)
                val tags = obj.optString("tags", "").trim().takeIf { it.isNotBlank() }?.take(140)
                add(AiOrganizationDecision(itemId, colId, title, tags))
            }
        }
    }
}
