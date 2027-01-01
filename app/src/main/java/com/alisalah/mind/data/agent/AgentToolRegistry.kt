package com.alisalah.mind.data.agent

import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.mcp.McpToolInfo
import org.json.JSONArray
import org.json.JSONObject

object AgentToolRegistry {

    fun buildToolsJson(
        settings: AppSettingsState,
        strictMode: Boolean,
        includeGoogleSearch: Boolean,
        accessibilityEnabled: Boolean,
        mcpTools: List<McpToolInfo>
    ): JSONArray {
        val arr = JSONArray()

        // 1) Built-in live Google Search (only outside strict mode)
        if (!strictMode && includeGoogleSearch && settings.agentGoogleSearchEnabled) {
            arr.put(JSONObject().put("type", "google_search"))
        }

        // 2) Memory / Knowledge tools
        arr.put(
            fn(
                name = "search_memory",
                description = "Searches the user's personal knowledge vault (Arabic BM25 + semantic search) for saved notes, facts, documents, FAQs, and preferences.",
                props = JSONObject().put("query", strProp("Search query in Arabic or English")),
                required = listOf("query")
            )
        )

        if (settings.agentAutoMemoryEnabled) {
            arr.put(
                fn(
                    name = "save_memory",
                    description = "Automatically saves or updates a durable fact, correction, preference, or personal detail about the user (deduplicates and auto-categorizes automatically). Call this whenever the user shares or corrects a fact about themselves.",
                    props = JSONObject()
                        .put("title", strProp("Short clear Arabic title"))
                        .put("content", strProp("Complete fact/correction to remember accurately"))
                        .put("tags", strProp("Comma-separated Arabic keywords")),
                    required = listOf("title", "content")
                )
            )
            arr.put(
                fn(
                    name = "forget_memory",
                    description = "Deletes an outdated or wrong memory item by its numeric item_id ONLY when the user explicitly asks to forget or remove it.",
                    props = JSONObject().put("item_id", intProp("Numeric item_id from search_memory")),
                    required = listOf("item_id")
                )
            )
        }

        // 3) Phone files & catalog tools
        arr.put(
            fn(
                name = "search_phone_files",
                description = "Searches the indexed /sdcard storage file catalog by filename, extension, or folder.",
                props = JSONObject().put("query", strProp("Filename or extension keyword")),
                required = listOf("query")
            )
        )
        arr.put(
            fn(
                name = "read_phone_file",
                description = "Safely reads text content (up to 12 KB) from a user file inside /sdcard/ or /storage/emulated/0/. Blocked for sensitive/password files.",
                props = JSONObject().put("path", strProp("Full file path inside /sdcard/ or /storage/emulated/0/")),
                required = listOf("path")
            )
        )

        // 4) Device, Notifications, Contacts & Web
        arr.put(
            fn(
                name = "get_device_status",
                description = "Returns current phone battery level, date/time, storage, and RAM status.",
                props = JSONObject(),
                required = emptyList()
            )
        )
        arr.put(
            fn(
                name = "get_recent_notifications",
                description = "Searches recent messaging notifications captured by the notification listener.",
                props = JSONObject()
                    .put("query", strProp("Optional sender name or keyword filter"))
                    .put("limit", intProp("Max items to return (default 15)")),
                required = emptyList()
            )
        )
        arr.put(
            fn(
                name = "find_contact_profile",
                description = "Finds a contact/person profile (phone, relationship, preferred tone, notes) by name.",
                props = JSONObject().put("name", strProp("Person name")),
                required = listOf("name")
            )
        )
        arr.put(
            fn(
                name = "open_app",
                description = "Opens an installed Android app (including user's companion apps like محاسبي AI, معرضي, مشغّلي, وِرد) by name or package.",
                props = JSONObject().put("app_name", strProp("App display name or package name")),
                required = listOf("app_name")
            )
        )
        if (!strictMode) {
            arr.put(
                fn(
                    name = "fetch_web_page",
                    description = "Fetches and extracts readable text from a public http/https webpage URL.",
                    props = JSONObject().put("url", strProp("Full http or https URL")),
                    required = listOf("url")
                )
            )
        }

        // 5) Confirmation-gated phone action card
        arr.put(
            fn(
                name = "prepare_phone_action",
                description = "Prepares a confirmation card for the user to send WhatsApp/SMS, place a call, set an alarm, or add a calendar event. Never executes silently.",
                props = JSONObject()
                    .put(
                        "type",
                        JSONObject()
                            .put("type", "string")
                            .put("enum", JSONArray(listOf("whatsapp", "sms", "call", "alarm", "calendar")))
                            .put("description", "Action type")
                    )
                    .put("recipient", strProp("Recipient name"))
                    .put("phone", strProp("Phone number if known"))
                    .put("title", strProp("Alarm or event title"))
                    .put("text", strProp("Message body"))
                    .put("hour", intProp("Hour 0-23 for alarm"))
                    .put("minute", intProp("Minute 0-59 for alarm")),
                required = listOf("type")
            )
        )

        // 6) Accessibility / Screen Reader & Navigation tools (Piaaz-style)
        if (accessibilityEnabled) {
            arr.put(
                fn(
                    name = "read_current_screen",
                    description = "Reads visible non-sensitive text, input fields, and clickable buttons from the currently open Android app screen. Banking apps and password fields are automatically blocked.",
                    props = JSONObject(),
                    required = emptyList()
                )
            )
            arr.put(
                fn(
                    name = "click_screen_element",
                    description = "Clicks a visible button or item on the current Android screen by its label ONLY when explicitly requested by the user.",
                    props = JSONObject().put("label", strProp("Exact visible button text or content description")),
                    required = listOf("label")
                )
            )
            arr.put(
                fn(
                    name = "long_click_screen_element",
                    description = "Performs a long-press on a visible item on the current screen by its label.",
                    props = JSONObject().put("label", strProp("Visible label or content description")),
                    required = listOf("label")
                )
            )
            arr.put(
                fn(
                    name = "type_on_screen",
                    description = "Types text into the focused or labeled editable field on the current screen (strictly blocked on password fields and banking apps).",
                    props = JSONObject()
                        .put("text", strProp("Text to type"))
                        .put("field_hint", strProp("Optional field hint or label")),
                    required = listOf("text")
                )
            )
            arr.put(
                fn(
                    name = "scroll_screen",
                    description = "Scrolls or swipes the current screen in a given direction.",
                    props = JSONObject().put(
                        "direction",
                        JSONObject()
                            .put("type", "string")
                            .put("enum", JSONArray(listOf("down", "up", "left", "right")))
                            .put("description", "Scroll direction")
                    ),
                    required = listOf("direction")
                )
            )
            arr.put(
                fn(
                    name = "navigate_phone",
                    description = "Executes Android global navigation actions (back, home, recents, notifications, quick_settings, lock_screen, screenshot, power_dialog).",
                    props = JSONObject().put(
                        "action",
                        JSONObject()
                            .put("type", "string")
                            .put(
                                "enum",
                                JSONArray(
                                    listOf(
                                        "back", "home", "recents", "notifications",
                                        "quick_settings", "lock_screen", "screenshot", "power_dialog"
                                    )
                                )
                            )
                            .put("description", "Global Android navigation action")
                    ),
                    required = listOf("action")
                )
            )
        }

        // 6b) System Device Controls (volume, sound/DND, brightness, flashlight, calls, settings, links)
        arr.put(
            fn(
                name = "set_volume",
                description = "Sets or adjusts Android volume for media, ring, alarm, notification, or call stream.",
                props = JSONObject()
                    .put(
                        "stream",
                        JSONObject()
                            .put("type", "string")
                            .put("enum", JSONArray(listOf("media", "ring", "alarm", "notification", "call")))
                            .put("description", "Audio stream")
                    )
                    .put("percent", intProp("Target volume percentage 0-100"))
                    .put("delta", intProp("Optional relative step change, e.g. +2 or -2")),
                required = listOf("stream")
            )
        )
        arr.put(
            fn(
                name = "set_sound_mode",
                description = "Switches phone ringer or Do Not Disturb mode (normal, vibrate, silent, dnd_on, dnd_off).",
                props = JSONObject().put(
                    "mode",
                    JSONObject()
                        .put("type", "string")
                        .put("enum", JSONArray(listOf("normal", "vibrate", "silent", "dnd_on", "dnd_off")))
                        .put("description", "Sound or DND mode")
                ),
                required = listOf("mode")
            )
        )
        arr.put(
            fn(
                name = "set_brightness",
                description = "Adjusts screen brightness percentage (1-100) or enables automatic brightness (never alters auto-rotation).",
                props = JSONObject()
                    .put("percent", intProp("Brightness 1-100"))
                    .put("auto", JSONObject().put("type", "boolean").put("description", "Enable automatic brightness")),
                required = emptyList()
            )
        )
        arr.put(
            fn(
                name = "set_flashlight",
                description = "Turns the phone camera flashlight/torch ON or OFF.",
                props = JSONObject().put("enabled", JSONObject().put("type", "boolean").put("description", "true=ON, false=OFF")),
                required = listOf("enabled")
            )
        )
        arr.put(
            fn(
                name = "handle_incoming_call",
                description = "Answers or ends an active/ringing phone call when explicitly asked by the user.",
                props = JSONObject().put(
                    "action",
                    JSONObject()
                        .put("type", "string")
                        .put("enum", JSONArray(listOf("answer", "end")))
                        .put("description", "answer or end")
                ),
                required = listOf("action")
            )
        )
        arr.put(
            fn(
                name = "open_system_settings",
                description = "Opens a specific Android system settings screen (wifi, bluetooth, display, sound, battery, apps, location, accessibility, dnd, assistant, notifications, general).",
                props = JSONObject().put(
                    "section",
                    JSONObject()
                        .put("type", "string")
                        .put(
                            "enum",
                            JSONArray(
                                listOf(
                                    "wifi", "bluetooth", "display", "sound", "battery", "apps",
                                    "location", "accessibility", "dnd", "assistant", "notifications", "general"
                                )
                            )
                        )
                        .put("description", "Settings screen to open")
                ),
                required = listOf("section")
            )
        )
        arr.put(
            fn(
                name = "open_url",
                description = "Opens a public http/https link in the phone browser.",
                props = JSONObject().put("url", strProp("Full http or https URL")),
                required = listOf("url")
            )
        )
        arr.put(
            fn(
                name = "share_text",
                description = "Opens the Android share sheet with the provided text.",
                props = JSONObject().put("text", strProp("Text to share")),
                required = listOf("text")
            )
        )

        // 7) Safe allowlisted Read-Only Shell/Root tool
        if (settings.rootEnabled && settings.agentShellEnabled) {
            arr.put(
                fn(
                    name = "run_readonly_shell",
                    description = "Runs a strictly allowlisted read-only Android diagnostic shell command via root (ls, df, free, uptime, date, uname, getprop, wm size, dumpsys battery, find /sdcard). Mutations and chaining are blocked.",
                    props = JSONObject().put("command", strProp("Single read-only command")),
                    required = listOf("command")
                )
            )
        }

        // 8) Dynamic MCP Server tools (Phase 2)
        val seenNames = HashSet<String>()
        for (tool in mcpTools) {
            if (!seenNames.add(tool.geminiName)) continue
            val paramsObj = runCatching {
                val parsed = JSONObject(tool.inputSchemaJson)
                if (!parsed.has("type")) parsed.put("type", "object")
                parsed
            }.getOrElse { JSONObject().put("type", "object") }
            arr.put(
                JSONObject()
                    .put("type", "function")
                    .put("name", tool.geminiName)
                    .put("description", tool.description.take(400))
                    .put("parameters", paramsObj)
            )
        }

        return arr
    }

    fun statusLabelAr(toolName: String, mcpTools: List<McpToolInfo>): String {
        return when (toolName) {
            "search_memory" -> "🧠 يبحث في ذاكرتك..."
            "save_memory" -> "💾 يحفظ في ذاكرتك تلقائياً..."
            "forget_memory" -> "🗑️ يحدّث الذاكرة..."
            "search_phone_files" -> "🗂️ يبحث في فهرس ملفاتك..."
            "read_phone_file" -> "📄 يقرأ ملفاً من الهاتف..."
            "get_device_status" -> "📱 يفحص حالة الجهاز..."
            "get_recent_notifications" -> "🔔 يقرأ الإشعارات الأخيرة..."
            "find_contact_profile" -> "👤 يبحث في جهات الاتصال..."
            "open_app" -> "🚀 يفتح التطبيق..."
            "fetch_web_page" -> "🌐 يقرأ صفحة ويب..."
            "prepare_phone_action" -> "✅ يجهّز بطاقة تأكيد الإجراء..."
            "read_current_screen" -> "👁️ يقرأ الشاشة الحالية..."
            "click_screen_element" -> "👆 يضغط على عنصر في الشاشة..."
            "long_click_screen_element" -> "👇 يضغط مطوّلاً على عنصر..."
            "type_on_screen" -> "⌨️ يكتب في الشاشة..."
            "scroll_screen" -> "↕️ يمرّر الشاشة..."
            "navigate_phone" -> "🧭 يتنقّل في الهاتف..."
            "set_volume" -> "🔊 يضبط مستوى الصوت..."
            "set_sound_mode" -> "🔕 يغيّر وضع الصوت..."
            "set_brightness" -> "☀️ يضبط السطوع..."
            "set_flashlight" -> "🔦 يتحكم بالكشاف..."
            "handle_incoming_call" -> "📞 يتحكم بالمكالمة..."
            "open_system_settings" -> "⚙️ يفتح إعدادات النظام..."
            "open_url" -> "🔗 يفتح الرابط..."
            "share_text" -> "📤 يفتح قائمة المشاركة..."
            "run_readonly_shell" -> "⌨️ ينفّذ أمر فحص آمن..."
            else -> {
                val mcp = mcpTools.firstOrNull { it.geminiName == toolName }
                if (mcp != null) "🔌 يستدعي ${mcp.serverName}: ${mcp.rawName}..."
                else "⚙️ يشغّل أداة $toolName..."
            }
        }
    }

    private fun fn(name: String, description: String, props: JSONObject, required: List<String>): JSONObject {
        val params = JSONObject().put("type", "object")
        if (props.length() > 0) params.put("properties", props)
        if (required.isNotEmpty()) params.put("required", JSONArray(required))
        return JSONObject()
            .put("type", "function")
            .put("name", name)
            .put("description", description)
            .put("parameters", params)
    }

    private fun strProp(desc: String) = JSONObject().put("type", "string").put("description", desc)
    private fun intProp(desc: String) = JSONObject().put("type", "integer").put("description", desc)
}
