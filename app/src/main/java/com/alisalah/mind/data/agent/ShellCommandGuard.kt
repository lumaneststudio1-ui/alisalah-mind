package com.alisalah.mind.data.agent

import com.alisalah.mind.data.niko.PrivacyGuard

object ShellCommandGuard {

    private val FORBIDDEN_SUBSTRINGS = listOf(
        ";", "&&", "||", "|", ">", "<", "`", "$(", "\n", "\r",
        "rm ", "rm\t", "mv ", "cp ", "dd ", "mkfs", "chmod", "chown",
        "reboot", "shutdown", "poweroff", "pm uninstall", "pm clear",
        "pm disable", "pm install", "settings put", "setprop", "mount ",
        "umount", "iptables", "kill ", "pkill ", "am force-stop",
        "su ", "sh -c", "bash -c", "..", "/data/data", "/data/user",
        "/data/system", "shared_prefs", "keystore", "msgstore"
    )

    private val ALLOWED_PREFIXES = listOf(
        "ls", "df", "free", "uptime", "date", "uname", "getprop",
        "whoami", "id", "pwd", "wm size", "wm density",
        "dumpsys battery", "cat /proc/meminfo", "cat /proc/cpuinfo",
        "cat /proc/version", "ps -a", "du -sh /sdcard", "du -sh /storage/emulated/0",
        "find /sdcard", "find /storage/emulated/0", "head ", "wc -l /sdcard",
        "wc -l /storage/emulated/0"
    )

    sealed class Validation {
        data class Allowed(val cleanCommand: String) : Validation()
        data class Blocked(val reasonAr: String) : Validation()
    }

    fun validateReadOnly(rawCommand: String): Validation {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return Validation.Blocked("الأمر فارغ")
        if (cmd.length > 260) return Validation.Blocked("الأمر طويل جداً")
        val lower = cmd.lowercase()

        for (bad in FORBIDDEN_SUBSTRINGS) {
            if (lower.contains(bad)) {
                return Validation.Blocked("تم حظر الأمر لاحتوائه على عملية غير آمنة أو مقيدة ($bad).")
            }
        }

        val matchesAllowed = ALLOWED_PREFIXES.any { prefix ->
            lower == prefix || lower.startsWith("$prefix ") ||
                ((prefix.startsWith("find ") || prefix.startsWith("du ") || prefix.startsWith("wc ")) &&
                    lower.startsWith("$prefix/"))
        }
        if (!matchesAllowed) {
            return Validation.Blocked("يُسمح فقط بأوامر الفحص والقراءة الآمنة (مثل ls, df, free, uptime, getprop, dumpsys battery, find /sdcard).")
        }

        if (lower.startsWith("head ") || lower.startsWith("cat ")) {
            val parts = cmd.split(Regex("\\s+")).filter { it.startsWith("/") }
            for (p in parts) {
                val safeProc = p in setOf("/proc/meminfo", "/proc/cpuinfo", "/proc/version")
                if (!safeProc && (!PrivacyGuard.isSafeRootScanPath(p) || !PrivacyGuard.isSafeCatalogEntry(p, p.substringAfterLast('/')))) {
                    return Validation.Blocked("تم حظر قراءة هذا المسار لحماية الخصوصية والنظام.")
                }
            }
        }

        return Validation.Allowed(cmd)
    }
}
