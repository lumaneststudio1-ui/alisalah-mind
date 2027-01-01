package com.alisalah.mind

import com.alisalah.mind.data.niko.DeviceContextImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceContextImporterTest {

    @Test
    fun parsesMultiLineRootSmsAndFiltersOtp() {
        val raw = """
            Row: 0 address=770000001, body=وعليكم السلام ورحمة الله, date=1798827570451, type=2
            Row: 1 address=INFO, body=فاتورة شهرية 2
            تفاصيل إضافية 1001, date=1798817676910, type=1
            Row: 2 address=BANK, body=رمز التحقق الخاص بك 981234, date=1798817000000, type=1
        """.trimIndent()
        val (count, summary) = DeviceContextImporter.parseContentQuerySmsOutput(raw)
        assertEquals(2, count)
        assertTrue(summary.contains("وعليكم السلام"))
        assertTrue(summary.contains("فاتورة شهرية"))
        assertFalse(summary.contains("981234"))
        assertTrue(summary.contains("حجب 1"))
    }
}
