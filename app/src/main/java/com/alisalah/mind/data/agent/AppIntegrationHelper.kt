package com.alisalah.mind.data.agent

import android.content.Context
import android.content.Intent

data class CompanionAppEntry(
    val labelAr: String,
    val packageCandidates: List<String>
)

object AppIntegrationHelper {

    val ALI_COMPANION_APPS = listOf(
        CompanionAppEntry("محاسبي AI", listOf("com.hisabati.app", "com.hisabati", "com.alisalah.hisabati")),
        CompanionAppEntry("معرضي", listOf("com.alisalah.gallery")),
        CompanionAppEntry("مشغّلي", listOf("com.alisalah.player")),
        CompanionAppEntry("وِرد", listOf("com.alisalah.wird"))
    )

    fun launchByNameOrPackage(context: Context, query: String): Result<String> {
        val q = query.trim().lowercase()
        val pm = context.packageManager

        // 1) Try exact package name
        if (q.contains('.')) {
            pm.getLaunchIntentForPackage(query.trim())?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return Result.success("تم فتح $query ✓")
            }
        }

        // 2) Try Ali's companion apps first
        for (entry in ALI_COMPANION_APPS) {
            if (entry.labelAr.lowercase().contains(q) || q.contains(entry.labelAr.lowercase())) {
                for (pkg in entry.packageCandidates) {
                    pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        return Result.success("تم فتح ${entry.labelAr} ✓")
                    }
                }
            }
        }

        // 3) Fallback: search installed launcher apps by display label
        val apps = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
        for (appInfo in apps) {
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault("")
            if (label.lowercase().contains(q)) {
                pm.getLaunchIntentForPackage(appInfo.packageName)?.let { intent ->
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return Result.success("تم فتح $label ✓")
                }
            }
        }
        return Result.failure(IllegalStateException("لم أجد تطبيقاً باسم «$query» مثبتاً على الجهاز."))
    }
}
