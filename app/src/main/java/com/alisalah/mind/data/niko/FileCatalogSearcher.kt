package com.alisalah.mind.data.niko

import com.alisalah.mind.data.local.FileCatalogEntity
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileCatalogSearcher {

    private val FILE_INTENT_TOKENS = setOf(
        "ملف", "ملفات", "ابحث", "بحث", "وين", "دور", "مجلد", "مسار", "مكان",
        "تحميل", "تنزيل", "حملتها", "نزلتها", "اخر", "احدث", "اكبر", "حجم",
        "apk", "pdf", "zip", "rar", "doc", "docx", "xlsx", "pptx", "txt", "md",
        "json", "csv", "mp4", "mkv", "mp3", "m4a", "wav", "jpg", "jpeg", "png",
        "file", "files", "find", "search", "where", "folder", "path", "download",
        "صوره", "صور", "فيديو", "فيديوهات", "صوت", "مستند", "مستندات", "نسخه"
    )

    private val EXT_ALIASES = mapOf(
        "صوره" to setOf("jpg", "jpeg", "png", "webp", "heic"),
        "صور" to setOf("jpg", "jpeg", "png", "webp", "heic"),
        "فيديو" to setOf("mp4", "mkv", "avi", "mov", "webm"),
        "فيديوهات" to setOf("mp4", "mkv", "avi", "mov", "webm"),
        "صوت" to setOf("mp3", "m4a", "wav", "ogg", "opus", "aac", "flac"),
        "مستند" to setOf("pdf", "doc", "docx", "txt", "md", "xlsx", "pptx"),
        "مستندات" to setOf("pdf", "doc", "docx", "txt", "md", "xlsx", "pptx"),
        "تطبيق" to setOf("apk", "xapk", "apks"),
        "مضغوط" to setOf("zip", "rar", "7z", "tar", "gz"),
        "apk" to setOf("apk", "xapk", "apks"),
        "pdf" to setOf("pdf"),
        "zip" to setOf("zip", "rar", "7z"),
        "txt" to setOf("txt", "md", "log"),
        "md" to setOf("md", "txt"),
        "json" to setOf("json"),
        "csv" to setOf("csv", "xlsx")
    )

    fun parseFindPrintfOutput(rawOutput: String): List<FileCatalogEntity> {
        val result = ArrayList<FileCatalogEntity>(2048)
        for (line in rawOutput.lineSequence()) {
            if (line.isBlank()) continue
            val firstTab = line.indexOf('\t')
            if (firstTab <= 0) continue
            val secondTab = line.indexOf('\t', firstTab + 1)
            if (secondTab <= firstTab) continue

            val sizeBytes = line.substring(0, firstTab).trim().toLongOrNull() ?: 0L
            val mtimeSec = line.substring(firstTab + 1, secondTab).trim().substringBefore('.').toLongOrNull() ?: 0L
            val path = line.substring(secondTab + 1).trim()
            if (path.isEmpty() || !path.startsWith('/')) continue

            val slashIdx = path.lastIndexOf('/')
            val name = if (slashIdx >= 0) path.substring(slashIdx + 1) else path
            if (name.isEmpty()) continue
            if (!PrivacyGuard.isSafeCatalogEntry(path, name)) continue

            val parentDir = if (slashIdx > 0) path.substring(0, slashIdx) else "/"
            val ext = name.substringAfterLast('.', "").lowercase()
                .takeIf { it.length in 1..10 && name.contains('.') && !name.startsWith('.') }.orEmpty()

            result.add(
                FileCatalogEntity(
                    path = path,
                    name = name,
                    normalizedName = ArabicTextNormalizer.normalize("$name ${parentDir.substringAfterLast('/')}"),
                    ext = ext,
                    parentDir = parentDir,
                    sizeBytes = sizeBytes,
                    modifiedEpochMs = mtimeSec * 1000L
                )
            )
        }
        return result
    }

    fun shouldInjectCatalogContext(question: String): Boolean {
        val tokens = ArabicTextNormalizer.tokenize(question, removeStopWords = false)
        return tokens.any { it in FILE_INTENT_TOKENS || ArabicTextNormalizer.stemVariant(it) in FILE_INTENT_TOKENS }
    }

    fun search(
        query: String,
        catalog: List<FileCatalogEntity>,
        limit: Int = 15
    ): List<FileCatalogEntity> {
        if (catalog.isEmpty()) return emptyList()
        val normQuery = ArabicTextNormalizer.normalize(query)
        val tokens = ArabicTextNormalizer.tokenize(query, removeStopWords = true)
            .ifEmpty { ArabicTextNormalizer.tokenize(query, removeStopWords = false) }

        val wantsRecent = tokens.any { it in setOf("اخر", "احدث", "جديد", "جديده", "recent", "latest") }
        val wantsLargest = tokens.any { it in setOf("اكبر", "اضخم", "حجم", "مساحه", "largest", "biggest") }

        val extFilters = mutableSetOf<String>()
        val nameTerms = mutableListOf<String>()
        for (t in tokens) {
            val stem = ArabicTextNormalizer.stemVariant(t)
            val extAlias = EXT_ALIASES[t] ?: EXT_ALIASES[stem]
            if (extAlias != null) {
                extFilters.addAll(extAlias)
            } else if (t !in FILE_INTENT_TOKENS && stem !in FILE_INTENT_TOKENS && t.length >= 2) {
                nameTerms.add(t)
            }
        }

        // Pure "latest files" / "largest files" queries
        if (nameTerms.isEmpty()) {
            val filtered = if (extFilters.isNotEmpty()) catalog.filter { it.ext in extFilters } else catalog
            return when {
                wantsLargest -> filtered.sortedByDescending { it.sizeBytes }.take(limit)
                wantsRecent -> filtered.sortedByDescending { it.modifiedEpochMs }.take(limit)
                extFilters.isNotEmpty() -> filtered.sortedByDescending { it.modifiedEpochMs }.take(limit)
                else -> filtered.sortedByDescending { it.modifiedEpochMs }.take(limit)
            }
        }

        return catalog.mapNotNull { file ->
            if (extFilters.isNotEmpty() && file.ext !in extFilters) return@mapNotNull null
            val haystack = file.normalizedName
            val pathNorm = ArabicTextNormalizer.normalize(file.path)
            var score = 0
            for (term in nameTerms) {
                val stem = ArabicTextNormalizer.stemVariant(term)
                when {
                    haystack.contains(term) -> score += 10
                    stem.length >= 3 && haystack.contains(stem) -> score += 7
                    pathNorm.contains(term) -> score += 4
                }
            }
            if (normQuery.length >= 3 && haystack.contains(normQuery)) score += 12
            if (score <= 0) null else file to score
        }
            .sortedWith(
                compareByDescending<Pair<FileCatalogEntity, Int>> { it.second }
                    .thenByDescending { it.first.modifiedEpochMs }
            )
            .take(limit)
            .map { it.first }
    }

    fun formatCatalogContextForAi(
        query: String,
        matches: List<FileCatalogEntity>,
        totalIndexed: Int
    ): String {
        if (totalIndexed == 0) return ""
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return buildString {
            append("=== نتائج البحث في فهرس ذاكرة الهاتف الكاملة ($totalIndexed ملف مفهرس) ===\n")
            if (matches.isEmpty()) {
                append("(لم يتم العثور على ملف مطابق للاستعلام: $query)\n")
            } else {
                matches.forEachIndexed { idx, f ->
                    val sz = formatSize(f.sizeBytes)
                    val dt = if (f.modifiedEpochMs > 0L) fmt.format(Date(f.modifiedEpochMs)) else ""
                    append("${idx + 1}. ${f.name} | الحجم: $sz | التعديل: $dt\n   المسار: ${f.path}\n")
                }
            }
            append("---\n")
        }
    }

    fun formatSize(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
            bytes >= 1_024L -> String.format(Locale.US, "%.0f KB", bytes / 1_024.0)
            else -> "$bytes B"
        }
    }
}
