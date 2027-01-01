package com.alisalah.mind.data.rag

object ArabicTextNormalizer {
    private val DIACRITICS_REGEX = Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")
    private val TATWEEL_REGEX = Regex("\\u0640+")
    private val NON_WORD_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val STOP_WORDS = setOf(
        "في", "من", "الي", "علي", "عن", "مع", "هذا", "هذه", "ذلك", "تلك",
        "الذي", "التي", "الذين", "ما", "ماذا", "من", "متي", "اين", "كيف",
        "لماذا", "هل", "كم", "اي", "ايه", "او", "ام", "ثم", "لكن", "بل",
        "لا", "لم", "لن", "قد", "كان", "كانت", "يكون", "تكون", "ان", "انا",
        "انت", "انتي", "هو", "هي", "هم", "هن", "نحن", "فيها", "فيه", "منها",
        "منه", "اليها", "اليه", "عليها", "عليه", "عندي", "عندك", "وش", "ايش",
        "شو", "ليش", "كيف", "وين", "اشتي", "اريد", "اعطني", "اخبرني",
        "قول", "قل", "لي", "لك", "له", "لها", "لنا", "كل", "بعض", "غير",
        "بين", "تحت", "فوق", "قبل", "بعد", "خلال", "حول", "مثل", "فقط",
        "مين", "منو", "شنهو", "وانا", "ومين", "ووين", "وانت", "وانتي", "وهو", "وهي",
        "وكيف", "وليش", "وايش", "وشو", "اللي", "الي", "هنا",
        "the", "is", "are", "was", "were", "a", "an", "of", "to", "in",
        "for", "on", "with", "at", "by", "from", "as", "it", "this", "that",
        "what", "where", "when", "how", "why", "who", "which", "and", "or",
        "my", "your", "me", "tell", "about", "can", "you"
    )

    fun normalize(input: String): String {
        if (input.isBlank()) return ""
        val withoutDiacritics = input
            .replace(DIACRITICS_REGEX, "")
            .replace(TATWEEL_REGEX, "")

        val sb = StringBuilder(withoutDiacritics.length)
        for (ch in withoutDiacritics) {
            val mapped = when (ch) {
                'أ', 'إ', 'آ', 'ٱ', 'ٲ', 'ٳ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                '٠' -> '0'
                '١' -> '1'
                '٢' -> '2'
                '٣' -> '3'
                '٤' -> '4'
                '٥' -> '5'
                '٦' -> '6'
                '٧' -> '7'
                '٨' -> '8'
                '٩' -> '9'
                else -> ch.lowercaseChar()
            }
            sb.append(mapped)
        }
        return sb.toString()
            .replace(NON_WORD_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun tokenize(input: String, removeStopWords: Boolean = true): List<String> {
        val norm = normalize(input)
        if (norm.isEmpty()) return emptyList()
        return norm.split(' ')
            .filter { token ->
                token.length >= 2 && (!removeStopWords || token !in STOP_WORDS)
            }
    }

    /**
     * Generates lightweight Arabic stem variants by stripping common prefixes (ال/وال/بال/لال/كال/و/ف/ب/ل/ك).
     */
    fun stemVariant(token: String): String {
        if (token.length <= 3) return token
        val prefixes = listOf("وال", "بال", "كال", "لال", "فال", "ال")
        for (p in prefixes) {
            if (token.startsWith(p) && token.length - p.length >= 3) {
                return token.removePrefix(p)
            }
        }
        if (token.length >= 5 && token[0] in charArrayOf('و', 'ف', 'ب', 'ل', 'ك')) {
            return token.substring(1)
        }
        return token
    }

    private val IDENTITY_PHRASES = listOf(
        "من انا", "انا مين", "وانا مين", "مين انا", "منو انا", "وانا منو", "من اكون",
        "عرفني بنفسي", "كلمني عني", "اخبرني عني", "حدثني عني",
        "وش تعرف عني", "ايش تعرف عني", "شو بتعرف عني", "ماذا تعرف عني",
        "معلوماتي", "بياناتي", "ملفي الشخصي", "سيرتي", "شخصيتي",
        "وين اسكن", "اين اسكن", "عنواني", "سكني", "بيتي",
        "who am i", "about me", "my profile"
    )

    /**
     * Detects colloquial or formal questions asking about the user's own identity/profile
     * so RAG pulls complete pinned & personal chunks instead of relying solely on keyword overlap.
     */
    fun isIdentityQuery(query: String): Boolean {
        val norm = normalize(query)
        if (norm.isEmpty()) return false
        return IDENTITY_PHRASES.any { norm.contains(it) }
    }

    /**
     * Returns expanded tokens (original + light stem) for robust recall on Arabic morphology.
     */
    fun expandedQueryTerms(query: String): Set<String> {
        val tokens = tokenize(query, removeStopWords = true)
            .ifEmpty { tokenize(query, removeStopWords = false) }
        val result = LinkedHashSet<String>()
        for (t in tokens) {
            result.add(t)
            val s = stemVariant(t)
            if (s.length >= 2) result.add(s)
        }
        return result
    }
}
