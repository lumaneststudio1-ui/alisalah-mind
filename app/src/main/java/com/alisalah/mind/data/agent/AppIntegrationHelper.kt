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
            aliases = listOf("محاسبي", "hisabati", "حساباتي", "محاسبي ai"),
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
        )
    )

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

        // 2) Try Ali's companion apps with diacritic-insensitive Arabic aliases
        for (entry in ALI_COMPANION_APPS) {
            val hit = entry.aliases.any { alias ->
                val aNorm = ArabicTextNormalizer.normalize(alias)
                qNorm.contains(aNorm) || aNorm.contains(qNorm)
            } || ArabicTextNormalizer.normalize(entry.labelAr).contains(qNorm)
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
        return Result.failure(IllegalStateException("لم أجد تطبيقاً باسم «$query» مثبتاً على الجهاز."))
    }
}
