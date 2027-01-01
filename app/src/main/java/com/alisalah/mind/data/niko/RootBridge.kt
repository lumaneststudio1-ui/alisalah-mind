package com.alisalah.mind.data.niko

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class RootFileEntry(
    val path: String,
    val name: String,
    val content: String
)

object RootBridge {

    private fun execSu(command: String): Pair<Int, String> {
        return runCatching {
            val proc = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val code = proc.waitFor()
            code to out.trim()
        }.getOrElse { -1 to (it.message ?: "su failed") }
    }

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        val (code, out) = execSu("id")
        code == 0 && out.contains("uid=0")
    }

    suspend fun readDeviceStatusSummary(): String? = withContext(Dispatchers.IO) {
        val (code, out) = execSu(
            "cat /proc/meminfo | head -n 3; echo '---'; df -h /data | tail -n 1; echo '---'; dumpsys battery | grep -E 'level|temperature' | head -n 2"
        )
        if (code != 0 || out.isBlank()) null else out.take(600)
    }

    /**
     * Reads safe text-based files inside a user-approved folder path via root.
     * Strictly enforced through [PrivacyGuard.isSafeRootScanPath] and [PrivacyGuard.isSafeRootFileName].
     */
    suspend fun scanSafeTextFiles(
        folderPath: String,
        maxFiles: Int = 20,
        maxBytesPerFile: Int = 60_000
    ): Result<List<RootFileEntry>> = withContext(Dispatchers.IO) {
        if (!PrivacyGuard.isSafeRootScanPath(folderPath)) {
            return@withContext Result.failure(
                SecurityException("تم حظر هذا المسار لحماية بيانات النظام والبنوك وكلمات السر. اختر مجلداً داخل /sdcard/")
            )
        }
        val escaped = folderPath.replace("'", "'\\''")
        val (findCode, findOut) = execSu("find '$escaped' -maxdepth 3 -type f 2>/dev/null | head -n 80")
        if (findCode != 0) {
            return@withContext Result.failure(IllegalStateException("تعذر فحص المجلد عبر الروت — تأكد من منح صلاحية su للتطبيق."))
        }

        val entries = mutableListOf<RootFileEntry>()
        for (line in findOut.lines()) {
            if (entries.size >= maxFiles) break
            val filePath = line.trim()
            if (filePath.isEmpty()) continue
            val name = File(filePath).name
            if (!PrivacyGuard.isSafeRootScanPath(filePath)) continue
            if (!PrivacyGuard.isSafeRootFileName(name)) continue
            val escFile = filePath.replace("'", "'\\''")
            val (readCode, content) = execSu("head -c $maxBytesPerFile '$escFile'")
            if (readCode == 0 && content.isNotBlank() && !PrivacyGuard.containsSensitiveSecret(content)) {
                entries.add(RootFileEntry(path = filePath, name = name, content = content))
            }
        }
        Result.success(entries)
    }
}
