package com.alisalah.mind.data.agent

import android.content.Context
import android.content.Intent
import com.alisalah.mind.data.rag.ArabicTextNormalizer

data class CompanionAppEntry(
    val labelAr: String,
    val aliases: List<String>,
    val packageCandidates: List<String>
)

object AppIntegrationHelper {

    val ALI_COMPANION_APPS = listOf(
        CompanionAppEntry(
            labelAr = "محاسبي AI",
            aliases = listOf("محاسبي", "hisabati", "حساباتي", "محاسبي ai", "hisabti"),
            packageCandidates = listOf("com.alisalah.hisabati", "com.hisabati.app", "com.hisabati")
        ),
        CompanionAppEntry(
            labelAr = "تحكم محاسبي",
            aliases = listOf("تحكم محاسبي", "hisabati control", "كونترول"),
            packageCandidates = listOf("com.alisalah.hisabati.control")
        ),
        CompanionAppEntry(
            labelAr = "معرضي",
            aliases = listOf("معرضي", "معرض الصور", "gallery"),
            packageCandidates = listOf("com.alisalah.gallery")
        ),
        CompanionAppEntry(
            labelAr = "مشغّلي",
            aliases = listOf("مشغلي", "مشغل الفيديو", "player"),
            packageCandidates = listOf("com.alisalah.player")
        ),
        CompanionAppEntry(
            labelAr = "وِرد",
            aliases = listOf("ورد", "الاذكار", "اذكار", "wird"),
            packageCandidates = listOf("com.alisalah.wird")
        ),
        CompanionAppEntry(
            labelAr = "مترجم الشاشة",
            aliases = listOf("مترجم الشاشه", "الترجمه", "ترجمه", "screen translate"),
            packageCandidates = listOf("com.alisalah.screentranslate")
        ),
        CompanionAppEntry(
            labelAr = "الحافظة",
            aliases = listOf("الحافظه", "حافظتي", "clipvault"),
            packageCandidates = listOf("com.alisalah.clipvault")
        ),
        CompanionAppEntry(
            labelAr = "AntiGem",
            aliases = listOf("antigem", "antigam", "انتيجيم", "انتي جيم", "انتيجام"),
            packageCandidates = listOf("ai.antigem")
        ),
        CompanionAppEntry(
            labelAr = "RootForge",
            aliases = listOf("rootforge", "روت فورج"),
            packageCandidates = listOf("com.antigem.rootforge")
        ),
        CompanionAppEntry(
            labelAr = "AppNetGuard",
            aliases = listOf("appnetguard", "حارس الشبكه"),
            packageCandidates = listOf("com.antigem.appnetguard")
        )
    )

    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    fun isFuzzyMatch(queryNorm: String, candidateNorm: String): Boolean {
        if (queryNorm.isEmpty() || candidateNorm.isEmpty()) return false
        if (candidateNorm.contains(queryNorm) || queryNorm.contains(candidateNorm)) return true
        val maxDist = when {
            queryNorm.length >= 8 -> 2
            queryNorm.length >= 5 -> 2
            else -> 1
        }
        return levenshteinDistance(queryNorm, candidateNorm) <= maxDist ||
            candidateNorm.split(' ').any { word ->
                word.length >= 4 && levenshteinDistance(queryNorm, word) <= maxDist
            }
    }

    fun launchByNameOrPackage(context: Context, query: String): Result<String> {
        val raw = query.trim()
        if (raw.isEmpty()) {
            return Result.failure(IllegalArgumentException("اذكر اسم التطبيق أولاً."))
        }
        val qNorm = ArabicTextNormalizer.normalize(raw)
        val pm = context.packageManager

        // 1) Try exact package name
        if (raw.contains('.') && !raw.contains(' ')) {
            pm.getLaunchIntentForPackage(raw)?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return Result.success("تم فتح $raw ✓")
            }
        }

        // 2) Try Ali's companion apps with diacritic-insensitive & fuzzy matching
        for (entry in ALI_COMPANION_APPS) {
            val hit = entry.aliases.any { alias ->
                isFuzzyMatch(qNorm, ArabicTextNormalizer.normalize(alias))
            } || isFuzzyMatch(qNorm, ArabicTextNormalizer.normalize(entry.labelAr))
            if (hit) {
                for (pkg in entry.packageCandidates) {
                    pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        return Result.success("تم فتح ${entry.labelAr} ✓")
                    }
                }
            }
        }

        // 3) Fallback: search ALL launcher apps via MAIN/LAUNCHER intent (<queries> enabled)
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = runCatching { pm.queryIntentActivities(mainIntent, 0) }.getOrDefault(emptyList())
        // Exact/contains first
        for (ri in resolveInfos) {
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
            val lNorm = ArabicTextNormalizer.normalize(label)
            val pkg = ri.activityInfo?.packageName ?: continue
            if ((lNorm.isNotEmpty() && (lNorm.contains(qNorm) || qNorm.contains(lNorm))) ||
                pkg.lowercase().contains(raw.lowercase())
            ) {
                pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return Result.success("تم فتح $label ✓")
                }
            }
        }
        // Fuzzy fallback for typos (e.g. "antigam" -> "AntiGem")
        for (ri in resolveInfos) {
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
            val lNorm = ArabicTextNormalizer.normalize(label)
            val pkg = ri.activityInfo?.packageName ?: continue
            val pkgTail = pkg.substringAfterLast('.')
            if (isFuzzyMatch(qNorm, lNorm) || isFuzzyMatch(qNorm, pkgTail.lowercase())) {
                pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return Result.success("تم فتح $label ✓")
                }
            }
        }
        return Result.failure(IllegalStateException("لم أجد تطبيقاً باسم «$query» مثبتاً على الجهاز."))
    }

    private val DIRECT_OPEN_REGEX = Regex(
        "^(?:من\\s+فضلك\\s+|يا\\s+يزن\\s+)?(?:افتح|شغل|شغّل|افتحلي|افتح\\s+لي)\\s+(?:تطبيق|برنامج|app)?\\s*(.+?)[.!?؟]*$",
        RegexOption.IGNORE_CASE
    )
    private val FAKE_OPEN_APP_JSON_REGEX = Regex(
        "(?:```(?:json)?\\s*)?\\{\\s*\"type\"\\s*:\\s*\"open_app\"\\s*,\\s*\"(?:app|app_name|package)\"\\s*:\\s*\"([^\"]+)\"\\s*\\}(?:\\s*```)?",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    /**
     * Extracts app name from short direct commands like "افتح تطبيق antigam" or "افتح محاسبي".
     */
    fun extractDirectOpenAppQuery(userMessage: String): String? {
        val trimmed = userMessage.trim()
        if (trimmed.length > 60 || trimmed.contains('؟') || trimmed.contains('?')) return null
        val match = DIRECT_OPEN_REGEX.matchEntire(trimmed) ?: return null
        val candidate = match.groupValues[1].trim()
        if (candidate.length < 2) return null
        // Skip generic pronouns/file/control/settings references so normal chat/control commands aren't intercepted
        val norm = ArabicTextNormalizer.normalize(candidate)
        if (norm in setOf(
                "الكاميرا", "الملف", "الصوره", "الرابط", "الموقع", "ملف", "صوره",
                "المحادثه", "الاعدادات", "الكشاف", "الفلاش", "الاشعارات", "الشاشه",
                "عدم الازعاج", "الصامت", "الاهتزاز", "الواي فاي", "البلوتوث", "السطوع", "الصوت"
            ) || norm.startsWith("اعدادات ")
        ) {
            return null
        }
        return candidate
    }

    /**
     * Safety net: parses any accidental raw JSON `{"type":"open_app","app":"..."}` emitted by an LLM
     * when tool calling fell back to text streaming.
     */
    fun extractFakeOpenAppJsonTarget(replyText: String): Pair<String, String>? {
        val match = FAKE_OPEN_APP_JSON_REGEX.find(replyText) ?: return null
        val target = match.groupValues[1].trim().takeIf { it.isNotBlank() } ?: return null
        return match.value to target
    }
}
