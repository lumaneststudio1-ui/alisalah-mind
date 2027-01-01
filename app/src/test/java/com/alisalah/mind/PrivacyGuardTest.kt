package com.alisalah.mind

import com.alisalah.mind.data.niko.PrivacyGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyGuardTest {

    @Test
    fun blocksBankingAndPasswordApps() {
        assertTrue(PrivacyGuard.isBlockedPackage("com.kuraimi.bank"))
        assertTrue(PrivacyGuard.isBlockedPackage("com.google.android.apps.authenticator2"))
        assertTrue(PrivacyGuard.isBlockedPackage("com.x8bit.bitwarden"))
        assertTrue(PrivacyGuard.isBlockedPackage("com.alisalah.mind"))
        assertFalse(PrivacyGuard.isBlockedPackage("com.whatsapp"))
        assertFalse(PrivacyGuard.isBlockedPackage("org.telegram.messenger"))
    }

    @Test
    fun detectsOtpAndSecrets() {
        assertTrue(PrivacyGuard.containsSensitiveSecret("رمز التحقق الخاص بك هو 482910"))
        assertTrue(PrivacyGuard.containsSensitiveSecret("Your OTP verification code is 123456"))
        assertTrue(PrivacyGuard.containsSensitiveSecret("Card: 4111 2222 3333 4444"))
        assertFalse(PrivacyGuard.containsSensitiveSecret("يا أحمد وينك اليوم نلتقي؟"))
    }

    @Test
    fun enforcesSafeRootScanPaths() {
        assertTrue(PrivacyGuard.isSafeRootScanPath("/sdcard/Documents"))
        assertTrue(PrivacyGuard.isSafeRootScanPath("/storage/emulated/0/Download/Notes"))
        assertFalse(PrivacyGuard.isSafeRootScanPath("/data/data/com.whatsapp"))
        assertFalse(PrivacyGuard.isSafeRootScanPath("/system/etc"))
        assertFalse(PrivacyGuard.isSafeRootScanPath("/sdcard/../data"))
        assertFalse(PrivacyGuard.isSafeRootScanPath("/sdcard/Android/data/com.kuraimi.bank"))
        assertTrue(PrivacyGuard.isSafeRootFileName("notes.md"))
        assertFalse(PrivacyGuard.isSafeRootFileName("alisalah-release.jks"))
    }
}
