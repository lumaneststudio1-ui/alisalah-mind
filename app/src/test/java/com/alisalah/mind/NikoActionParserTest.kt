package com.alisalah.mind

import com.alisalah.mind.data.niko.NikoActionParser
import com.alisalah.mind.data.niko.NikoActionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NikoActionParserTest {

    @Test
    fun extractsWhatsAppActionAndCleansVisibleText() {
        val raw = """
            أكيد! جهّزت لك رسالة ودّية لأحمد، اضغط تأكيد لفتح واتساب.
            <<<ACTION
            {"type":"whatsapp","recipient":"أحمد","phone":"967777123456","text":"يا هلا يا أحمد كيفك اليوم؟"}
            ACTION>>>
        """.trimIndent()
        val parsed = NikoActionParser.parse(raw)
        assertFalse(parsed.visibleText.contains("ACTION"))
        assertTrue(parsed.visibleText.contains("جهّزت لك"))
        assertEquals(1, parsed.actions.size)
        assertEquals(NikoActionType.WHATSAPP, parsed.actions[0].type)
        assertEquals("أحمد", parsed.actions[0].recipient)
        assertEquals("967777123456", parsed.actions[0].phone)
    }
}
