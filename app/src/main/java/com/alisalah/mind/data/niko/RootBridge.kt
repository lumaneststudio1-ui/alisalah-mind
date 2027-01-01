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
     * Workaround for Android 16 sms_restricted view bug when user explicitly enabled root mode.
     * Caller MUST filter sensitive OTP/password rows via [PrivacyGuard.containsSensitiveSecret].
     */
    suspend fun querySmsViaRoot(maxMessages: Int = 80): String? = withContext(Dispatchers.IO) {
        val safeCap = maxMessages.coerceIn(1, 200)
        val (code, out) = execSu(
            "content query --uri content://sms --projection address:body:date:type --sort \"date DESC\" 2>/dev/null | head -n ${safeCap * 6}"
        )
        if (code == 0 && out.contains("Row:")) out else null
    }

    /**
     * Indexes the ENTIRE phone storage (/storage/emulated/0) metadata in a few seconds
     * using Toybox `find -printf` (fast, safe, metadata-only: size, mtime, path).
     */
    suspend fun scanFullStorageCatalog(
        rootDir: String = "/storage/emulated/0",
        maxDepth: Int = 7
    ): Result<List<com.alisalah.mind.data.local.FileCatalogEntity>> = withContext(Dispatchers.IO) {
        val safeRoot = when {
            rootDir.trim() == "/sdcard" || rootDir.trim() == "/sdcard/" -> "/storage/emulated/0"
            rootDir.trim().isEmpty() -> "/storage/emulated/0"
            else -> rootDir.trim().trimEnd('/')
        }
        if (!PrivacyGuard.isSafeRootScanPath(safeRoot)) {
            return@withContext Result.failure(
                SecurityException("مسار غير مسموح به — اختر /sdcard أو مجلداً داخله.")
            )
        }
        val escaped = safeRoot.replace("'", "'\\''")
        val cmd = "find '$escaped' -maxdepth $maxDepth " +
            "\\( -name '.thumbnails' -o -name 'code_cache' -o -name 'cache' -o -name '.trash' \\) -prune " +
            "-o -type f -printf '%s\\t%T@\\t%p\\n' 2>/dev/null"
        val (code, out) = execSu(cmd)
        if (code != 0 && out.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("تعذر فهرسة الذاكرة بالروت — تأكد من منح صلاحية su للتطبيق.")
            )
        }
        val entries = FileCatalogSearcher.parseFindPrintfOutput(out)
        Result.success(entries)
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

    /**
     * Safely reads up to [maxBytes] of text from a user-storage file, blocking sensitive paths/content.
     */
    suspend fun readSafeFileText(
        filePath: String,
        maxBytes: Int = 12_000,
        useRootIfNeeded: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPath = when {
            filePath.trim().startsWith("/sdcard/") -> "/storage/emulated/0/" + filePath.trim().removePrefix("/sdcard/")
            else -> filePath.trim()
        }
        val name = File(cleanPath).name
        if (!PrivacyGuard.isSafeRootScanPath(cleanPath) || !PrivacyGuard.isSafeCatalogEntry(cleanPath, name)) {
            return@withContext Result.failure(SecurityException("تم حظر قراءة هذا المسار لحماية الخصوصية والأمان."))
        }
        val direct = runCatching {
            val f = File(cleanPath)
            if (f.exists() && f.isFile && f.canRead()) {
                f.inputStream().use { ins ->
                    val buf = ByteArray(maxBytes.coerceIn(512, 32_000))
                    val read = ins.read(buf)
                    if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
                }
            } else null
        }.getOrNull()

        val content = direct ?: if (useRootIfNeeded) {
            val esc = cleanPath.replace("'", "'\\''")
            val (code, out) = execSu("head -c ${maxBytes.coerceIn(512, 32_000)} '$esc'")
            if (code == 0) out else null
        } else null

        if (content.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("تعذر قراءة الملف أو أنه فارغ (تأكد من المسار أو فعّل الروت)."))
        }
        if (PrivacyGuard.containsSensitiveSecret(content)) {
            return@withContext Result.failure(SecurityException("يحتوي الملف على بيانات حساسة (OTP/كلمات سر) لذلك تم حجبه."))
        }
        Result.success(content)
    }

    /**
     * Executes an allowlisted read-only diagnostic shell command via root.
     */
    suspend fun runReadOnlyCommand(rawCommand: String): Result<String> = withContext(Dispatchers.IO) {
        when (val check = com.alisalah.mind.data.agent.ShellCommandGuard.validateReadOnly(rawCommand)) {
            is com.alisalah.mind.data.agent.ShellCommandGuard.Validation.Blocked ->
                Result.failure(SecurityException(check.reasonAr))
            is com.alisalah.mind.data.agent.ShellCommandGuard.Validation.Allowed -> {
                val (code, out) = execSu(check.cleanCommand)
                val trimmed = out.take(6_000)
                if (code == 0 || trimmed.isNotBlank()) {
                    Result.success(trimmed.ifBlank { "(لا توجد مخرجات)" })
                } else {
                    Result.failure(IllegalStateException("تعذر تنفيذ الأمر (exit=$code) — تحقق من صلاحية الروت."))
                }
            }
        }
    }
}
