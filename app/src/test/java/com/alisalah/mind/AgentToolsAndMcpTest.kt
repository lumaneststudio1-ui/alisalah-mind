package com.alisalah.mind

import com.alisalah.mind.data.agent.AgentToolRegistry
import com.alisalah.mind.data.agent.AppIntegrationHelper
import com.alisalah.mind.data.agent.DeviceControlHelper
import com.alisalah.mind.data.agent.DirectDeviceAction
import com.alisalah.mind.data.agent.ShellCommandGuard
import com.alisalah.mind.data.live.GeminiLiveProtocol
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.mcp.McpClient
import com.alisalah.mind.data.mcp.McpJsonCodec
import com.alisalah.mind.data.mcp.McpServerConfig
import com.alisalah.mind.data.mcp.McpToolInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolsAndMcpTest {

    @Test
    fun shellGuardAllowsSafeReadOnlyAndBlocksMutationsOrChaining() {
        assertTrue(ShellCommandGuard.validateReadOnly("df -h") is ShellCommandGuard.Validation.Allowed)
        assertTrue(ShellCommandGuard.validateReadOnly("dumpsys battery") is ShellCommandGuard.Validation.Allowed)
        assertTrue(ShellCommandGuard.validateReadOnly("find /sdcard/Download") is ShellCommandGuard.Validation.Allowed)

        assertTrue(ShellCommandGuard.validateReadOnly("rm -rf /sdcard/x") is ShellCommandGuard.Validation.Blocked)
        assertTrue(ShellCommandGuard.validateReadOnly("ls /sdcard && reboot") is ShellCommandGuard.Validation.Blocked)
        assertTrue(ShellCommandGuard.validateReadOnly("cat /data/data/com.bank/prefs") is ShellCommandGuard.Validation.Blocked)
        assertTrue(ShellCommandGuard.validateReadOnly("ls /sdcard | grep a") is ShellCommandGuard.Validation.Blocked)
    }

    @Test
    fun mcpClientParsesPlainJsonAndSsePayloads() {
        val plain = """{"jsonrpc":"2.0","id":1,"result":{"tools":[{"name":"ping"}]}}"""
        val p1 = McpClient.parseJsonRpcPayload(plain, "application/json")
        assertNotNull(p1)
        assertTrue(p1!!.has("result"))

        val sse = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}]}}\n\n"
        val p2 = McpClient.parseJsonRpcPayload(sse, "text/event-stream")
        assertNotNull(p2)
        assertEquals(2, p2!!.getInt("id"))
    }

    @Test
    fun mcpCodecRoundTripsServersAndSanitizesToolNames() {
        val name = McpJsonCodec.sanitizeToolName("my-bridge!", "codemagic.get-build")
        assertTrue(name.startsWith("mcp_my_bridge_"))
        assertTrue(!name.contains('.'))

        val srv = listOf(
            McpServerConfig(
                id = "srv1",
                name = "Bridge",
                url = "https://example.com/mcp",
                authToken = "tok_123",
                enabled = true,
                cachedTools = listOf(
                    McpToolInfo("srv1", "Bridge", "hello", name, "Say hi", """{"type":"object"}""")
                )
            )
        )
        val raw = McpJsonCodec.serialize(srv, encryptToken = { "ENC:$it" })
        val decoded = McpJsonCodec.deserialize(raw, decryptToken = { it.removePrefix("ENC:") })
        assertEquals(1, decoded.size)
        assertEquals("tok_123", decoded[0].authToken)
        assertEquals(1, decoded[0].cachedTools.size)
    }

    @Test
    fun registryCombinesGoogleSearchLocalToolsAndMcpToolsOnlyWhenAllowed() {
        val settings = AppSettingsState(
            agentGoogleSearchEnabled = true,
            agentAutoMemoryEnabled = true,
            rootEnabled = true,
            agentShellEnabled = true
        )
        val mcp = listOf(
            McpToolInfo("s1", "Srv", "ping", "mcp_s1_ping", "Ping server", """{"type":"object"}""")
        )
        val hybrid = AgentToolRegistry.buildToolsJson(
            settings = settings,
            strictMode = false,
            includeGoogleSearch = true,
            accessibilityEnabled = true,
            mcpTools = mcp
        )
        val names = (0 until hybrid.length()).map {
            val o = hybrid.getJSONObject(it)
            if (o.optString("type") == "google_search") "google_search" else o.optString("name")
        }.toSet()
        assertTrue("google_search" in names)
        assertTrue("save_memory" in names)
        assertTrue("read_current_screen" in names)
        assertTrue("run_readonly_shell" in names)
        assertTrue("mcp_s1_ping" in names)

        val strict = AgentToolRegistry.buildToolsJson(
            settings = settings,
            strictMode = true,
            includeGoogleSearch = true,
            accessibilityEnabled = false,
            mcpTools = emptyList()
        )
        val strictNames = (0 until strict.length()).map {
            val o = strict.getJSONObject(it)
            if (o.optString("type") == "google_search") "google_search" else o.optString("name")
        }.toSet()
        assertTrue("google_search" !in strictNames)
        assertTrue("fetch_web_page" !in strictNames)
        assertTrue("read_current_screen" !in strictNames)
        assertTrue("navigate_phone" !in strictNames)
        assertTrue("set_flashlight" in strictNames)
        assertTrue("set_sound_mode" in strictNames)
        assertTrue("open_system_settings" in strictNames)

        assertTrue("navigate_phone" in names)
        assertTrue("scroll_screen" in names)
        assertTrue("type_on_screen" in names)
        assertTrue("long_click_screen_element" in names)
    }

    @Test
    fun deviceControlParserRecognizesNavigationAndControlsWithoutHijackingAppLaunch() {
        assertEquals(DirectDeviceAction.Navigate("back"), DeviceControlHelper.extractDirectDeviceAction("ارجع للخلف"))
        assertEquals(DirectDeviceAction.Navigate("home"), DeviceControlHelper.extractDirectDeviceAction("الشاشة الرئيسية"))
        assertEquals(DirectDeviceAction.Navigate("screenshot"), DeviceControlHelper.extractDirectDeviceAction("خذ لقطة شاشة"))
        assertEquals(DirectDeviceAction.Scroll("down"), DeviceControlHelper.extractDirectDeviceAction("انزل لتحت"))
        assertEquals(DirectDeviceAction.Flashlight(true), DeviceControlHelper.extractDirectDeviceAction("شغّل الكشاف"))
        assertEquals(DirectDeviceAction.Flashlight(false), DeviceControlHelper.extractDirectDeviceAction("طفّي الكشاف"))
        assertEquals(DirectDeviceAction.SoundMode("dnd_on"), DeviceControlHelper.extractDirectDeviceAction("فعّل عدم الإزعاج"))
        assertEquals(DirectDeviceAction.SoundMode("silent"), DeviceControlHelper.extractDirectDeviceAction("وضع الصامت"))
        assertEquals(DirectDeviceAction.OpenSettings("wifi"), DeviceControlHelper.extractDirectDeviceAction("افتح إعدادات الواي فاي"))
        assertEquals(DirectDeviceAction.VolumeAdjust("media", percent = 80), DeviceControlHelper.extractDirectDeviceAction("ارفع الصوت 80%"))
        assertEquals(DirectDeviceAction.IncomingCall("answer"), DeviceControlHelper.extractDirectDeviceAction("رد على المكالمة"))

        // Questions should never trigger direct device actions
        assertEquals(null, DeviceControlHelper.extractDirectDeviceAction("كيف افتح اعدادات الواي فاي؟"))
        // App launch regex must not hijack control phrases
        assertEquals(null, AppIntegrationHelper.extractDirectOpenAppQuery("شغّل الكشاف"))
        assertEquals(null, AppIntegrationHelper.extractDirectOpenAppQuery("افتح إعدادات الواي فاي"))

        // Live call declarations must include new NON_BLOCKING control tools
        val liveTools = GeminiLiveProtocol.buildLiveToolDeclarations()
        val liveNames = (0 until liveTools.length()).map { liveTools.getJSONObject(it).getString("name") }.toSet()
        assertTrue("navigate_phone" in liveNames)
        assertTrue("scroll_screen" in liveNames)
        assertTrue("type_on_screen" in liveNames)
        assertTrue("set_flashlight" in liveNames)
        assertTrue("set_sound_mode" in liveNames)
        assertTrue("set_brightness" in liveNames)
        assertTrue("handle_incoming_call" in liveNames)
    }
}
