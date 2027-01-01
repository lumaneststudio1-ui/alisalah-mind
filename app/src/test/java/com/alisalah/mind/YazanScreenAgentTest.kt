package com.alisalah.mind

import com.alisalah.mind.data.agent.AdaptiveVadDetector
import com.alisalah.mind.data.agent.AudioCaptureHelper
import com.alisalah.mind.data.agent.ScreenAgentAction
import com.alisalah.mind.data.agent.YazanScreenAgent
import com.alisalah.mind.data.niko.PrivacyGuard
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    @Test
    fun adaptiveVadDetectsSoftSpeechAndIgnoresInitialTap() {
        val vad = AdaptiveVadDetector(silenceEndMs = 1_400L, silentSourceProbeMs = 900L, noSpeechTimeoutMs = 7_500L)
        // Chunk 0 simulates a loud finger tap on the floating orb — must be ignored
        val tap = vad.onChunk(rms = 1_500.0, chunkMaxAbs = 4_000, elapsedMs = 100L)
        assertFalse(tap.speechActive)
        // Quiet room baseline (RMS ~60)
        vad.onChunk(rms = 60.0, chunkMaxAbs = 180, elapsedMs = 200L)
        vad.onChunk(rms = 65.0, chunkMaxAbs = 190, elapsedMs = 300L)
        // Soft speech at RMS ~310 (previously missed by fixed 950.0 threshold!)
        val s1 = vad.onChunk(rms = 310.0, chunkMaxAbs = 900, elapsedMs = 400L)
        assertFalse(s1.speechActive) // waits for 2nd consecutive hit
        val s2 = vad.onChunk(rms = 320.0, chunkMaxAbs = 950, elapsedMs = 500L)
        assertTrue(s2.speechJustStarted)
        assertTrue(s2.speechActive)
        // Silence ends utterance after >= 1400ms
        val end = vad.onChunk(rms = 45.0, chunkMaxAbs = 120, elapsedMs = 1_950L)
        assertTrue(end.shouldEndSilence)
    }

    @Test
    fun adaptiveVadAdaptsToNoisyRoomAndAbortsPureZeroStreams() {
        val silentVad = AdaptiveVadDetector(silentSourceProbeMs = 900L)
        assertFalse(silentVad.onChunk(0.0, 0, 500L).shouldAbortSilentStream)
        assertTrue(silentVad.onChunk(0.0, 0, 950L).shouldAbortSilentStream)

        val noisyVad = AdaptiveVadDetector()
        noisyVad.onChunk(0.0, 0, 100L)
        noisyVad.onChunk(250.0, 600, 200L)
        noisyVad.onChunk(260.0, 620, 300L)
        // Ambient fan noise at RMS ~300 must not trigger speech when noiseFloor is ~255 (start threshold ~663)
        val fan = noisyVad.onChunk(300.0, 700, 400L)
        val fan2 = noisyVad.onChunk(310.0, 720, 500L)
        assertFalse(fan.speechActive)
        assertFalse(fan2.speechActive)
        // Clear voice above adapted threshold triggers immediately
        val voice = noisyVad.onChunk(1_100.0, 3_200, 600L)
        assertTrue(voice.speechActive)
    }

    @Test
    fun normalizesQuietPcmAndEvaluatesSoftCaptureFallback() {
        val quiet = ByteArray(4)
        val qBuf = ByteBuffer.wrap(quiet).order(ByteOrder.LITTLE_ENDIAN)
        qBuf.putShort(1_000)
        qBuf.putShort(-1_000)
        val boosted = AudioCaptureHelper.normalizePcm16IfQuiet(quiet)
        val bBuf = ByteBuffer.wrap(boosted).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(6_000, bBuf.getShort(0).toInt()) // capped at 6x gain
        assertEquals(-6_000, bBuf.getShort(2).toInt())

        val zeros = ByteArray(4)
        assertTrue(zeros.contentEquals(AudioCaptureHelper.normalizePcm16IfQuiet(zeros)))

        assertTrue(AudioCaptureHelper.shouldAcceptSoftCapture(180.0, 600, 80.0, manualStop = false, pcmBytes = 16_000))
        assertTrue(AudioCaptureHelper.shouldAcceptSoftCapture(90.0, 300, 60.0, manualStop = true, pcmBytes = 14_000))
        assertFalse(AudioCaptureHelper.shouldAcceptSoftCapture(0.0, 0, 100.0, manualStop = true, pcmBytes = 32_000))
        assertFalse(AudioCaptureHelper.shouldAcceptSoftCapture(400.0, 1_200, 100.0, manualStop = true, pcmBytes = 4_000))
    }

    @Test
    fun detectsStopListeningPhrasesWithoutBlockingRealCommands() {
        assertTrue(YazanScreenAgent.isStopListeningPhrase("توقف"))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("خلاص"))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("اسكت"))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("يا يزن خلاص"))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("وقف الاستماع."))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("مع السلامة"))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("كفاية"))
        assertTrue(YazanScreenAgent.isStopListeningPhrase("stop listening"))

        assertFalse(YazanScreenAgent.isStopListeningPhrase("ادخل"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("اخرج"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("انزل"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("ارجع"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("اقفل الشاشة"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("اقفل الواي فاي"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("اقفل المكالمة"))
        assertFalse(YazanScreenAgent.isStopListeningPhrase("بس افتح يوتيوب"))
    }
}
