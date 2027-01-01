package com.alisalah.mind.data.niko

import com.alisalah.mind.data.rag.ArabicTextNormalizer

data class WakeMatchResult(
    val matched: Boolean,
    val commandAfterWakeWord: String = ""
)

object WakeWordMatcher {
    fun match(heardText: String, rawWakeWords: String): WakeMatchResult {
        val normHeard = ArabicTextNormalizer.normalize(heardText)
        if (normHeard.isEmpty()) return WakeMatchResult(false)

        val candidates = rawWakeWords
            .split(',', '،', '\n')
            .map { ArabicTextNormalizer.normalize(it) }
            .filter { it.length >= 2 }
            .sortedByDescending { it.length }

        for (wake in candidates) {
            val idx = normHeard.indexOf(wake)
            if (idx >= 0) {
                val after = normHeard.substring(idx + wake.length).trim()
                return WakeMatchResult(matched = true, commandAfterWakeWord = after)
            }
        }
        return WakeMatchResult(false)
    }
}
