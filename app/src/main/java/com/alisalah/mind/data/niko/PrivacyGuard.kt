package com.alisalah.mind.data.niko

object PrivacyGuard {

    /**
     * Packages whose notifications and app data directories are ALWAYS blocked for security.
     */
    private val BLOCKED_PACKAGE_TOKENS = listOf(
        "bank", "banking", "wallet", "pay", "paypal", "kuraimi", "mfloos",
        "floosak", "jawali", "onecash", "jeeb", "cash", "finance", "crypto",
        "binance", "trustwallet", "metamask", "authenticator", "authy", "totp",
        "otp", "bitwarden", "1password", "keepass", "lastpass", "dashlane",
        "protonpass", "vault", "keychain", "biometric", "settings", "android.gms",
        "vending", "securitycenter", "alipay", "venmo", "stripe", "revolut", "wise",
        "stc.pay", "stcpay", "mada", "applepay", "samsungpay", "gpay"
    )

    private val SENSITIVE_TEXT_REGEXES = listOf(
        Regex("(?i)\\b(otp|2fa|verification code|security code|one[- ]time password|passcode|pin code|cvv)\\b"),
        Regex("(رمز\\s*التحقق|كود\\s*التحقق|رمز\\s*التفعيل|كود\\s*التفعيل|رمز\\s*الأمان|كود\\s*الدخول|كلمة\\s*المرور|كلمة\\s*السر|الرقم\\s*السري)"),
        Regex("\\b\\d{4}[ -]?\\d{4}[ -]?\\d{4}[ -]?\\d{4}\\b") // credit/debit card pattern
    )

    private val BLOCKED_FILENAME_TOKENS = listOf(
        ".jks", ".keystore", ".kdbx", ".p12", ".pfx", ".pem", ".key",
        "password", "passwd", "secret", "wallet", "seed", "mnemonic", "recovery"
    )

    private val SAFE_ROOT_PREFIXES = listOf(
        "/sdcard/",
        "/storage/emulated/0/"
    )

    private val FORBIDDEN_ROOT_TOKENS = listOf(
        "/data/data", "/data/user", "/data/system", "/system/", "/vendor/",
        "/proc/", "/dev/", "/sys/", "shared_prefs", "keystore", "databases/msgstore"
    )

    val DEFAULT_ALLOWED_MESSAGING_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.google.android.apps.messaging",
        "org.fossify.messages",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.google.android.gm"
    )

    private val SCREEN_AGENT_BLOCKED_TOKENS = listOf(
        "bank", "banking", "wallet", "pay", "paypal", "kuraimi", "mfloos",
        "floosak", "jawali", "onecash", "jeeb", "cash", "finance", "crypto",
        "binance", "trustwallet", "metamask", "authenticator", "authy", "totp",
        "bitwarden", "1password", "keepass", "lastpass", "dashlane",
        "protonpass", "keychain", "biometric", "securitycenter",
        "alipay", "venmo", "stripe", "revolut", "wise", "stc.pay", "stcpay",
        "mada", "applepay", "samsungpay", "gpay"
    )

    fun isBlockedPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        if (lower == "com.alisalah.mind") return true
        return BLOCKED_PACKAGE_TOKENS.any { token -> lower.contains(token) }
    }

    /**
     * Used by the visual screen agent: strictly blocks banks, wallets, crypto, and password managers,
     * while still allowing normal apps, Android Settings, Play Store, and leaving «عقلي».
     */
    fun isBlockedScreenAgentPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        if (lower.isBlank() || lower == "com.alisalah.mind") return false
        return SCREEN_AGENT_BLOCKED_TOKENS.any { token -> lower.contains(token) }
    }

    fun containsSensitiveSecret(text: String): Boolean {
        if (text.isBlank()) return false
        return SENSITIVE_TEXT_REGEXES.any { it.containsMatchIn(text) }
    }

    fun isSafeRootScanPath(rawPath: String): Boolean {
        val p = rawPath.trim()
        if (p.isEmpty()) return false
        val normalized = if (p.endsWith('/')) p else "$p/"
        val lower = normalized.lowercase()
        if (lower.contains("..")) return false
        if (FORBIDDEN_ROOT_TOKENS.any { lower.contains(it) }) return false
        if (BLOCKED_PACKAGE_TOKENS.any { lower.contains(it) }) return false
        return SAFE_ROOT_PREFIXES.any { lower.startsWith(it) }
    }

    fun isSafeRootFileName(fileName: String): Boolean {
        val lower = fileName.lowercase()
        if (BLOCKED_FILENAME_TOKENS.any { lower.contains(it) }) return false
        val ext = lower.substringAfterLast('.', "")
        return ext in setOf("txt", "md", "markdown", "json", "csv", "tsv", "log", "xml", "html", "htm")
    }

    /**
     * Metadata-only catalog indexing permits all file types (PDF, APK, ZIP, images, videos, docs...)
     * while still excluding sensitive keystore/password/seed filenames and blocked banking app paths.
     */
    fun isSafeCatalogEntry(path: String, fileName: String): Boolean {
        val lowerName = fileName.lowercase()
        if (BLOCKED_FILENAME_TOKENS.any { lowerName.contains(it) }) return false
        val lowerPath = path.lowercase()
        if (FORBIDDEN_ROOT_TOKENS.any { lowerPath.contains(it) }) return false
        if (lowerPath.contains("/android/data/") && BLOCKED_PACKAGE_TOKENS.any { lowerPath.contains(it) }) {
            return false
        }
        return true
    }
}
