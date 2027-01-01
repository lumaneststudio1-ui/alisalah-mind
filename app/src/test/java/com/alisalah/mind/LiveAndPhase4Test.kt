package com.alisalah.mind

import com.alisalah.mind.data.live.GeminiLiveProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAndPhase4Test {

    @Test
    fun buildsGemini38LiveSetupWithoutDeprecatedFields() {
        val setupRaw = GeminiLiveProtocol.buildSetupJson(
            systemInstruction = "أنت يزن",
            preferredVoiceName = "Orus",
            nonBlockingToolDeclarations = GeminiLiveProtocol.buildLiveToolDeclarations()
        )
        val obj = JSONObject(setupRaw).getJSONObject("setup")
        assertEquals("models/gemini-3.8-live", obj.getString("model"))
        val gen = obj.getJSONObject("generationConfig")
        assertFalse(gen.has("thinkingConfig"))
        assertFalse(obj.has("proactiveAudio"))
        assertFalse(gen.has("enableAffectiveDialog"))
        assertEquals(
            "Orus",
            gen.getJSONObject("speechConfig")
                .getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName")
        )
        // Custom voice_... IDs must not be placed inside prebuiltVoiceConfig
        val customSetup = JSONObject(
            GeminiLiveProtocol.buildSetupJson("sys", "voice_custom123")
        ).getJSONObject("setup").getJSONObject("generationConfig")
        assertFalse(customSetup.has("speechConfig"))
    }

    @Test
    fun parsesMultipartLiveServerEventWithAudioTranscriptInterruptAndToolCall() {
        val raw = """
            {
              "serverContent": {
                "interrupted": true,
                "turnComplete": true,
                "inputTranscription": {"text": "مرحباً"},
                "outputTranscription": {"text": "أهلاً بك"},
                "modelTurn": {
                  "parts": [
                    {"inlineData": {"mimeType": "audio/pcm;rate=24000", "data": "AAEC"}}
                  ]
                }
              },
              "toolCall": {
                "functionCalls": [
                  {"id": "tc_1", "name": "get_device_status", "args": {}}
                ]
              }
            }
        """.trimIndent()
        val ev = GeminiLiveProtocol.parseServerEvent(raw)
        assertTrue(ev.interrupted)
        assertTrue(ev.turnComplete)
        assertEquals("مرحباً", ev.inputTranscript)
        assertEquals("أهلاً بك", ev.outputTranscript)
        assertEquals(listOf("AAEC"), ev.audioChunksBase64)
        assertEquals(1, ev.toolCalls.size)
        assertEquals("tc_1", ev.toolCalls[0].id)
    }

    @Test
    fun buildsValidLiveToolResponseAndAudioChunkJson() {
        val audio = JSONObject(GeminiLiveProtocol.buildAudioChunkJson("AQID"))
            .getJSONObject("realtimeInput").getJSONObject("audio")
        assertEquals("audio/pcm;rate=16000", audio.getString("mimeType"))

        val resp = JSONObject(GeminiLiveProtocol.buildToolResponseJson("tc_1", "get_device_status", "battery=80%"))
            .getJSONObject("toolResponse").getJSONArray("functionResponses").getJSONObject(0)
        assertEquals("tc_1", resp.getString("id"))
        assertEquals("battery=80%", resp.getJSONObject("response").getString("result"))
    }

    @Test
    fun fuzzyMatchesTypoAppNamesLikeAntigam() {
        assertEquals(1, com.alisalah.mind.data.agent.AppIntegrationHelper.levenshteinDistance("antigam", "antigem"))
        assertTrue(com.alisalah.mind.data.agent.AppIntegrationHelper.isFuzzyMatch("antigam", "antigem"))
        assertTrue(com.alisalah.mind.data.agent.AppIntegrationHelper.isFuzzyMatch("محاسبي", "محاسبي ai"))
        assertEquals("antigam", com.alisalah.mind.data.agent.AppIntegrationHelper.extractDirectOpenAppQuery("افتح تطبيق antigam"))
        assertEquals("محاسبي", com.alisalah.mind.data.agent.AppIntegrationHelper.extractDirectOpenAppQuery("افتح محاسبي"))
        val fake = com.alisalah.mind.data.agent.AppIntegrationHelper.extractFakeOpenAppJsonTarget(
            "أبشر!\n```json\n{\"type\": \"open_app\", \"app\": \"ai.antigem\"}\n```"
        )
        assertEquals("ai.antigem", fake?.second)
    }
}
