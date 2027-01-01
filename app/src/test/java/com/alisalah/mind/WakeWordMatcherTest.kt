package com.alisalah.mind

import com.alisalah.mind.data.niko.WakeWordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordMatcherTest {

    @Test
    fun matchesArabicWakeWordAndExtractsCommand() {
        val res = WakeWordMatcher.match("يا نيكو وش آخر رسالة من أحمد", "يا نيكو, نيكو, يا عقلي")
        assertTrue(res.matched)
        assertEquals("وش اخر رساله من احمد", res.commandAfterWakeWord)

        val idle = WakeWordMatcher.match("اليوم الجو جميل", "يا نيكو, نيكو, يا عقلي")
        assertFalse(idle.matched)
    }
}
