package com.alisalah.mind.data.rag

data class TextChunkDraft(
    val index: Int,
    val content: String,
    val normalizedContent: String,
    val tokenEstimate: Int
)

object TextChunker {
    const val DEFAULT_MAX_CHARS = 900
    const val DEFAULT_OVERLAP_CHARS = 140

    fun chunk(
        rawText: String,
        maxChars: Int = DEFAULT_MAX_CHARS,
        overlapChars: Int = DEFAULT_OVERLAP_CHARS
    ): List<TextChunkDraft> {
        val cleaned = rawText.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (cleaned.isEmpty()) return emptyList()

        if (cleaned.length <= maxChars) {
            val norm = ArabicTextNormalizer.normalize(cleaned)
            return listOf(
                TextChunkDraft(
                    index = 0,
                    content = cleaned,
                    normalizedContent = norm,
                    tokenEstimate = estimateTokens(cleaned)
                )
            )
        }

        val paragraphs = cleaned.split(Regex("\\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val segments = mutableListOf<String>()
        for (p in paragraphs) {
            if (p.length <= maxChars) {
                segments.add(p)
            } else {
                segments.addAll(splitLongParagraph(p, maxChars))
            }
        }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (seg in segments) {
            if (current.isEmpty()) {
                current.append(seg)
            } else if (current.length + 2 + seg.length <= maxChars) {
                current.append("\n\n").append(seg)
            } else {
                chunks.add(current.toString().trim())
                val tail = computeOverlapTail(current.toString(), overlapChars)
                current.clear()
                if (tail.isNotEmpty()) {
                    current.append(tail).append("\n\n")
                }
                current.append(seg)
            }
        }
        if (current.isNotBlank()) {
            chunks.add(current.toString().trim())
        }

        return chunks.mapIndexed { idx, text ->
            TextChunkDraft(
                index = idx,
                content = text,
                normalizedContent = ArabicTextNormalizer.normalize(text),
                tokenEstimate = estimateTokens(text)
            )
        }
    }

    private fun splitLongParagraph(paragraph: String, maxChars: Int): List<String> {
        val sentences = paragraph.split(Regex("(?<=[.!؟!?\\n])\\s+"))
        val out = mutableListOf<String>()
        val buf = StringBuilder()

        for (s in sentences) {
            val trimmed = s.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.length > maxChars) {
                if (buf.isNotEmpty()) {
                    out.add(buf.toString().trim())
                    buf.clear()
                }
                var start = 0
                while (start < trimmed.length) {
                    val end = (start + maxChars).coerceAtMost(trimmed.length)
                    var cut = end
                    if (end < trimmed.length) {
                        val lastSpace = trimmed.lastIndexOf(' ', end)
                        if (lastSpace > start + maxChars / 2) cut = lastSpace
                    }
                    out.add(trimmed.substring(start, cut).trim())
                    start = if (cut < trimmed.length && trimmed[cut] == ' ') cut + 1 else cut
                }
            } else if (buf.isEmpty()) {
                buf.append(trimmed)
            } else if (buf.length + 1 + trimmed.length <= maxChars) {
                buf.append(' ').append(trimmed)
            } else {
                out.add(buf.toString().trim())
                buf.clear()
                buf.append(trimmed)
            }
        }
        if (buf.isNotEmpty()) {
            out.add(buf.toString().trim())
        }
        return out
    }

    private fun computeOverlapTail(text: String, overlapChars: Int): String {
        if (overlapChars <= 0 || text.length <= overlapChars) return ""
        val start = (text.length - overlapChars).coerceAtLeast(0)
        val spaceIdx = text.indexOf(' ', start)
        val cut = if (spaceIdx in start until text.length - 10) spaceIdx + 1 else start
        return text.substring(cut).trim()
    }

    fun estimateTokens(text: String): Int {
        // Rough conservative estimate for mixed Arabic/English text
        return (text.length / 3).coerceAtLeast(1)
    }
}
