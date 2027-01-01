package com.alisalah.mind

import com.alisalah.mind.data.agent.AudioCaptureHelper
import com.alisalah.mind.data.agent.ScreenAgentAction
import com.alisalah.mind.data.agent.YazanScreenAgent
import com.alisalah.mind.data.niko.PrivacyGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YazanScreenAgentTest {

    @Test
    fun parsesBatchedActionsIncludingDrawPathsAndFencedJson() {
        val raw = """
            ```json
            {
              "heard_ar": "افتح تطبيق الرسم وارسم أرنب",
              "status_ar": "يرسم الأرنب",
              "need_screenshot": false,
              "actions": [
                {"type":"open_app","app":"ibispaint"},
                {"type":"click_node","index":3},
                {"type":"type_text","index":5,"text":"منسف","submit":true},
                {"type":"swipe","x1":500,"y1":800,"x2":500,"y2":200,"duration_ms":240},
                {"type":"draw_paths","stroke_duration_ms":420,"strokes":[[[400,400],[500,300],[600,400]]]},
                {"type":"done","reply_ar":"خلصت يا غالي!"}
              ]
            }
            ```
        """.trimIndent()

        val parsed = YazanScreenAgent.parseAgentTurnJson(raw)
        assertNotNull(parsed)
        assertEquals("افتح تطبيق الرسم وارسم أرنب", parsed!!.heardAr)
        assertEquals(6, parsed.actions.size)
        assertTrue(parsed.actions[0] is ScreenAgentAction.OpenApp)
        assertTrue(parsed.actions[1] is ScreenAgentAction.ClickNode)
        assertEquals(ScreenAgentAction.TypeText("منسف", 5, true), parsed.actions[2])
        assertTrue(parsed.actions[3] is ScreenAgentAction.Swipe)
        val draw = parsed.actions[4] as ScreenAgentAction.DrawPaths
        assertEquals(1, draw.strokes.size)
        assertEquals(3, draw.strokes[0].size)
        assertEquals(ScreenAgentAction.Done("خلصت يا غالي!"), parsed.actions[5])
    }

    @Test
    fun normalizesCoordinatesAndDetectsVisualTasks() {
        assertEquals(540f, YazanScreenAgent.normalizedToPx(500, 1080), 0.5f)
        assertEquals(0f, YazanScreenAgent.normalizedToPx(-50, 1080), 0.5f)
        assertEquals(2400f, YazanScreenAgent.normalizedToPx(1200, 2400), 0.5f)

        assertTrue(YazanScreenAgent.needsScreenshot("ارسم لي أرنب", "jp.ne.ibis.ibispaintx.app", 30))
        assertTrue(YazanScreenAgent.needsScreenshot("شوف لي أزكى بيتزا", "com.talabat", 40))
        assertTrue(YazanScreenAgent.needsScreenshot("افتح اللعبة", "com.example.app", 3))
        assertFalse(YazanScreenAgent.needsScreenshot("ارجع للخلف", "com.android.settings", 20))
    }

    @Test
    fun wrapsPcmInValidRiffWaveHeader() {
        val pcm = ByteArray(3200)
        val wav = AudioCaptureHelper.pcm16ToWavBytes(pcm, 16_000, 1, 16)
        assertEquals(3244, wav.size)
        assertEquals("RIFF", String(wav.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(wav.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("data", String(wav.copyOfRange(36, 40), Charsets.US_ASCII))
    }

    @Test
    fun screenAgentPrivacyGuardBlocksFinancialsAndAllowsNormalApps() {
        assertTrue(PrivacyGuard.isBlockedScreenAgentPackage("com.kuraimi.bank"))
        assertTrue(PrivacyGuard.isBlockedScreenAgentPackage("com.binance.dev"))
        assertTrue(PrivacyGuard.isBlockedScreenAgentPackage("com.x8bit.bitwarden"))
        assertTrue(PrivacyGuard.isBlockedScreenAgentPackage("com.google.android.apps.authenticator2"))

        assertFalse(PrivacyGuard.isBlockedScreenAgentPackage("com.instagram.android"))
        assertFalse(PrivacyGuard.isBlockedScreenAgentPackage("com.talabat"))
        assertFalse(PrivacyGuard.isBlockedScreenAgentPackage("jp.ne.ibis.ibispaintx.app"))
        assertFalse(PrivacyGuard.isBlockedScreenAgentPackage("com.android.settings"))
        assertFalse(PrivacyGuard.isBlockedScreenAgentPackage("com.alisalah.mind"))
    }
}
