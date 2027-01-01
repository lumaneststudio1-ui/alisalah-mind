package com.alisalah.mind

import com.alisalah.mind.data.niko.FileCatalogSearcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileCatalogSearcherTest {

    @Test
    fun parsesFindPrintfOutputAndBlocksSensitiveFiles() {
        val raw = """
            2048000	1798000000.123	/storage/emulated/0/Download/alisalah-mind.apk
            10240	1798800000.000	/storage/emulated/0/Download/alisalah_full_profile.md
            2048	1798700000.000	/storage/emulated/0/Documents/alisalah-release.jks
            4096	1798600000.000	/storage/emulated/0/Android/data/com.kuraimi.bank/files/data.json
        """.trimIndent()
        val parsed = FileCatalogSearcher.parseFindPrintfOutput(raw)
        assertEquals(2, parsed.size)
        assertTrue(parsed.any { it.name == "alisalah-mind.apk" && it.ext == "apk" })
        assertTrue(parsed.any { it.name == "alisalah_full_profile.md" && it.ext == "md" })
        assertFalse(parsed.any { it.name.endsWith(".jks") })
        assertFalse(parsed.any { it.path.contains("kuraimi") })
    }

    @Test
    fun detectsFileIntentAndSearchesByNameAndExtension() {
        assertTrue(FileCatalogSearcher.shouldInjectCatalogContext("يا يزن وين ملف apk"))
        val raw = """
            2048000	1798000000	/storage/emulated/0/Download/invoice_jan.pdf
            512000	1798900000	/storage/emulated/0/Download/hisabati.apk
            120000	1798800000	/storage/emulated/0/Pictures/photo.jpg
        """.trimIndent()
        val catalog = FileCatalogSearcher.parseFindPrintfOutput(raw)
        val apkHits = FileCatalogSearcher.search("ابحث عن apk", catalog)
        assertEquals(1, apkHits.size)
        assertEquals("hisabati.apk", apkHits[0].name)

        val nameHits = FileCatalogSearcher.search("وين invoice", catalog)
        assertEquals("invoice_jan.pdf", nameHits.first().name)
    }
}
