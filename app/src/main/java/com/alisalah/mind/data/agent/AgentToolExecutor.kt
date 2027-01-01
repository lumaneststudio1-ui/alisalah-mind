package com.alisalah.mind.data.agent

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ingest.WebArticleExtractor
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.MindDao
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.mcp.McpClient
import com.alisalah.mind.data.mcp.McpServerConfig
import com.alisalah.mind.data.mcp.McpToolInfo
import com.alisalah.mind.data.niko.FileCatalogSearcher
import com.alisalah.mind.data.niko.RootBridge
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.LocalRetriever
import com.alisalah.mind.data.repository.MindRepository
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ToolExecutionResult(
    val outputText: String,
    val generatedActionJson: String? = null
)

class AgentToolExecutor(
    private val context: Context,
    private val dao: MindDao,
    private val repo: MindRepository,
    private val settings: AppSettingsState,
    private val mcpServers: List<McpServerConfig>,
    private val mcpTools: List<McpToolInfo>
) {

    suspend fun execute(name: String, args: JSONObject): ToolExecutionResult {
        return when (name) {
            "search_memory" -> {
                val q = args.optString("query", "").trim()
                val chunks = dao.getAllChunks()
                val isId = ArabicTextNormalizer.isIdentityQuery(q)
                val pinnedIds = if (isId) dao.getAllItems().filter { it.isPinned }.map { it.id }.toSet() else emptySet()
                val personalId = if (isId) dao.getAllCollections().firstOrNull { it.name.contains("شخصي") }?.id ?: 2L else null
                val hits = LocalRetriever.retrieve(q, chunks, topK = if (isId) 10 else 6, pinnedItemIds = pinnedIds, personalCollectionId = personalId)
                if (hits.isEmpty()) ToolExecutionResult("لم يُعثر على نتائج مطابقة في الذاكرة لـ «$q».")
                else ToolExecutionResult(
                    hits.joinToString("\n---\n") { r ->
                        "item_id=${r.chunk.itemId} | title=${r.chunk.title} (${r.chunk.sourceType.labelAr})\n${r.chunk.content.take(700)}"
                    }
                )
            }

            "save_memory" -> {
                if (!settings.agentAutoMemoryEnabled) {
                    return ToolExecutionResult("الذاكرة التلقائية معطّلة في الإعدادات.")
                }
                val title = args.optString("title", "").trim()
                val content = args.optString("content", "").trim()
                val tags = args.optString("tags", "").trim()
                if (content.isBlank()) return ToolExecutionResult("فشل: المحتوى فارغ.")
                val res = repo.addTextKnowledgeSmart(
                    title = title,
                    content = content,
                    collectionId = 1L,
                    sourceType = SourceType.CHAT_SAVE,
                    tags = tags,
                    autoOrganize = true,
                    allowAutoCategorize = true
                )
                ToolExecutionResult("item_id=${res.itemId} | ${res.statusMessageAr}")
            }

            "forget_memory" -> {
                val id = args.optLong("item_id", -1L)
                val item = dao.getItemById(id)
                    ?: return ToolExecutionResult("لم يُعثر على عنصر برقم $id.")
                repo.deleteItem(item)
                ToolExecutionResult("تم حذف «${item.title}» (item_id=$id) من الذاكرة.")
            }

            "search_phone_files" -> {
                val q = args.optString("query", "").trim()
                val all = dao.getAllCatalogFiles()
                if (all.isEmpty()) {
                    return ToolExecutionResult("فهرس الملفات فارغ حالياً — اطلب من المستخدم تشغيل «فهرسة الذاكرة الكاملة» من شاشة يزن.")
                }
                val hits = FileCatalogSearcher.search(q, all, limit = 15)
                if (hits.isEmpty()) ToolExecutionResult("لم يُعثر على ملفات تطابق «$q» ضمن ${all.size} ملف مفهرس.")
                else ToolExecutionResult(FileCatalogSearcher.formatCatalogContextForAi(q, hits, all.size))
            }

            "read_phone_file" -> {
                val path = args.optString("path", "").trim()
                RootBridge.readSafeFileText(path, maxBytes = 12_000, useRootIfNeeded = settings.rootEnabled).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("خطأ: ${it.message}") }
                )
            }

            "get_device_status" -> {
                val now = SimpleDateFormat("yyyy-MM-dd HH:mm (EEEE)", Locale("ar")).format(Date())
                val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
                val rootInfo = if (settings.rootEnabled) RootBridge.readDeviceStatusSummary().orEmpty() else ""
                ToolExecutionResult(
                    buildString {
                        append("الوقت: $now\n")
                        append("الجهاز: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})\n")
                        if (pct >= 0) append("البطارية: $pct%\n")
                        if (rootInfo.isNotBlank()) append("ملخص النظام:\n$rootInfo")
                    }.trim()
                )
            }

            "get_recent_notifications" -> {
                val q = ArabicTextNormalizer.normalize(args.optString("query", ""))
                val limit = args.optInt("limit", 15).coerceIn(1, 35)
                val events = dao.getRecentEvents(60).filter { ev ->
                    q.isBlank() ||
                        ArabicTextNormalizer.normalize("${ev.senderName} ${ev.messageText} ${ev.appLabel}").contains(q)
                }.take(limit)
                if (events.isEmpty()) ToolExecutionResult("لا توجد إشعارات مطابقة حالياً.")
                else ToolExecutionResult(
                    events.joinToString("\n") { ev ->
                        "[${ev.appLabel}] ${ev.senderName}: ${ev.messageText.take(160)}"
                    }
                )
            }

            "find_contact_profile" -> {
                val q = ArabicTextNormalizer.normalize(args.optString("name", ""))
                val matches = dao.getAllPeople().filter { p ->
                    ArabicTextNormalizer.normalize("${p.name} ${p.relationship} ${p.notes}").contains(q)
                }.take(8)
                if (matches.isEmpty()) ToolExecutionResult("لم يُعثر على شخص مطابق في ملف الأشخاص.")
                else ToolExecutionResult(
                    matches.joinToString("\n") { p ->
                        "الاسم: ${p.name} | هاتف: ${p.phone.ifBlank { "-" }} | علاقة: ${p.relationship.ifBlank { "-" }} | أسلوب: ${p.preferredTone.ifBlank { "-" }} | ملاحظات: ${p.notes.take(100)}"
                    }
                )
            }

            "open_app" -> {
                val target = args.optString("app_name", "").ifBlank { args.optString("app", "") }.trim()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    AppIntegrationHelper.launchByNameOrPackage(context, target)
                }.fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult(it.message ?: "تعذر فتح التطبيق") }
                )
            }

            "fetch_web_page" -> {
                val url = args.optString("url", "").trim()
                WebArticleExtractor.fetch(url).fold(
                    onSuccess = { ToolExecutionResult("العنوان: ${it.title}\n${it.content.take(7_000)}") },
                    onFailure = { ToolExecutionResult("تعذر جلب الصفحة: ${it.message}") }
                )
            }

            "prepare_phone_action" -> {
                val actionJson = args.toString()
                ToolExecutionResult(
                    outputText = "تم تجهيز بطاقة تأكيد الإجراء للمستخدم (لن يُنفّذ قبل موافقته).",
                    generatedActionJson = "<<<ACTION\n$actionJson\nACTION>>>"
                )
            }

            "read_current_screen" -> {
                val snap = MindAccessibilityService.getCurrentScreenSnapshot()
                    ?: return ToolExecutionResult("خدمة قراءة الشاشة غير مفعّلة في إعدادات Android Accessibility.")
                if (snap.blockedReason != null) {
                    ToolExecutionResult(snap.blockedReason)
                } else {
                    ToolExecutionResult(
                        "التطبيق النشط: ${snap.packageName}\n" +
                            snap.lines.joinToString("\n").ifBlank { "(الشاشة لا تحتوي نصاً مرئياً)" }
                    )
                }
            }

            "click_screen_element" -> {
                val label = args.optString("label", "").trim()
                MindAccessibilityService.clickByLabel(label).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر الضغط: ${it.message}") }
                )
            }

            "long_click_screen_element" -> {
                val label = args.optString("label", "").trim()
                MindAccessibilityService.longClickByLabel(label).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر الضغط المطوّل: ${it.message}") }
                )
            }

            "type_on_screen" -> {
                val text = args.optString("text", "")
                val hint = args.optString("field_hint", "").ifBlank { null }
                MindAccessibilityService.typeText(text, hint).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذرت الكتابة: ${it.message}") }
                )
            }

            "scroll_screen" -> {
                val dir = args.optString("direction", "down")
                MindAccessibilityService.scrollScreen(dir).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر التمرير: ${it.message}") }
                )
            }

            "navigate_phone" -> {
                val action = args.optString("action", "")
                MindAccessibilityService.performGlobalNavigation(action).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر التنقّل: ${it.message}") }
                )
            }

            "set_volume" -> {
                val stream = args.optString("stream", "media")
                val pct = if (args.has("percent") && !args.isNull("percent")) args.optInt("percent") else null
                val delta = if (args.has("delta") && !args.isNull("delta")) args.optInt("delta") else null
                DeviceControlHelper.setVolume(context, stream, pct, delta).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر ضبط الصوت: ${it.message}") }
                )
            }

            "set_sound_mode" -> {
                val mode = args.optString("mode", "normal")
                DeviceControlHelper.setSoundMode(context, mode).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر تغيير وضع الصوت: ${it.message}") }
                )
            }

            "set_brightness" -> {
                val pct = if (args.has("percent") && !args.isNull("percent")) args.optInt("percent") else null
                val auto = if (args.has("auto") && !args.isNull("auto")) args.optBoolean("auto") else null
                DeviceControlHelper.setBrightness(context, pct, auto).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر ضبط السطوع: ${it.message}") }
                )
            }

            "set_flashlight" -> {
                val enabled = args.optBoolean("enabled", false)
                DeviceControlHelper.setFlashlight(context, enabled).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر التحكم بالكشاف: ${it.message}") }
                )
            }

            "handle_incoming_call" -> {
                val action = args.optString("action", "")
                DeviceControlHelper.handleIncomingCall(context, action).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر تنفيذ إجراء المكالمة: ${it.message}") }
                )
            }

            "open_system_settings" -> {
                val section = args.optString("section", "general")
                DeviceControlHelper.openSystemSettings(context, section).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر فتح الإعدادات: ${it.message}") }
                )
            }

            "open_url" -> {
                val url = args.optString("url", "")
                DeviceControlHelper.openUrl(context, url).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر فتح الرابط: ${it.message}") }
                )
            }

            "share_text" -> {
                val text = args.optString("text", "")
                DeviceControlHelper.shareText(context, text).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("تعذر فتح المشاركة: ${it.message}") }
                )
            }

            "run_readonly_shell" -> {
                if (!settings.rootEnabled || !settings.agentShellEnabled) {
                    return ToolExecutionResult("أداة أوامر النظام معطّلة من الإعدادات.")
                }
                val cmd = args.optString("command", "")
                RootBridge.runReadOnlyCommand(cmd).fold(
                    onSuccess = { ToolExecutionResult(it) },
                    onFailure = { ToolExecutionResult("مرفوض: ${it.message}") }
                )
            }

            else -> {
                val mcpTool = mcpTools.firstOrNull { it.geminiName == name }
                    ?: return ToolExecutionResult("أداة غير معروفة: $name")
                val server = mcpServers.firstOrNull { it.id == mcpTool.serverId && it.enabled }
                    ?: return ToolExecutionResult("خادم MCP غير متاح: ${mcpTool.serverName}")
                when (val res = McpClient.callTool(server, mcpTool.rawName, args)) {
                    is AiOutcome.Success -> ToolExecutionResult(res.value)
                    is AiOutcome.Error -> ToolExecutionResult("خطأ من خادم ${server.name}: ${res.messageAr}")
                }
            }
        }
    }
}
