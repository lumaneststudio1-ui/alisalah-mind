package com.alisalah.mind.data.agent

import android.content.Context
import android.util.Base64
import android.util.Log
import com.alisalah.mind.data.ai.AiOutcome
import com.alisalah.mind.data.ai.GeminiResponseParser
import com.alisalah.mind.data.ai.GeminiTtsClient
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.MindDao
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.data.local.VoiceEngine
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import com.alisalah.mind.data.rag.LocalRetriever
import com.alisalah.mind.data.repository.MindRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

data class IndexedUiNode(
    val index: Int,
    val label: String,
    val role: String, // BTN, INPUT, SCROLL, TEXT
    val normCenterX: Int, // 0..1000
    val normCenterY: Int, // 0..1000
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean
)

data class IndexedScreenObservation(
    val packageName: String,
    val blockedReason: String? = null,
    val screenWidth: Int = 1080,
    val screenHeight: Int = 2400,
    val nodes: List<IndexedUiNode> = emptyList(),
    val screenshotJpegBase64: String? = null
)

sealed class ScreenAgentAction {
    data class Tap(val xNorm: Int, val yNorm: Int, val label: String = "") : ScreenAgentAction()
    data class DoubleTap(val xNorm: Int, val yNorm: Int) : ScreenAgentAction()
    data class LongPress(val xNorm: Int, val yNorm: Int) : ScreenAgentAction()
    data class Swipe(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val durationMs: Long = 280L) : ScreenAgentAction()
    data class DrawPaths(val strokes: List<List<Pair<Int, Int>>>, val strokeDurationMs: Long = 520L) : ScreenAgentAction()
    data class ClickNode(val nodeIndex: Int) : ScreenAgentAction()
    data class TypeText(val text: String, val nodeIndex: Int? = null, val submit: Boolean = true) : ScreenAgentAction()
    data class OpenApp(val appName: String) : ScreenAgentAction()
    data class Navigate(val action: String) : ScreenAgentAction()
    data class Flashlight(val enabled: Boolean) : ScreenAgentAction()
    data class SetVolume(val stream: String, val percent: Int?, val delta: Int?) : ScreenAgentAction()
    data class SetSoundMode(val mode: String) : ScreenAgentAction()
    data class SetBrightness(val percent: Int?, val auto: Boolean?) : ScreenAgentAction()
    data class OpenSettings(val section: String) : ScreenAgentAction()
    data class SearchMemory(val query: String) : ScreenAgentAction()
    data class SaveMemory(val title: String, val content: String) : ScreenAgentAction()
    data class Wait(val ms: Long) : ScreenAgentAction()
    data class Done(val replyAr: String) : ScreenAgentAction()
}

data class ScreenAgentTurn(
    val heardAr: String = "",
    val statusAr: String = "",
    val needScreenshot: Boolean = false,
    val actions: List<ScreenAgentAction> = emptyList()
)

/**
 * Piaaz-beating visual autonomous phone operator:
 * - One-shot multimodal Voice (WAV audio) OR Text + Indexed UI Tree + Optional Screenshot -> Gemini Flash
 * - Batched action execution (taps, swipes, node clicks, typing+Enter, freeform multi-stroke drawing!)
 * - Personal vault integration (search_memory / save_memory)
 * - Strictly blocked on banking/wallet/password apps via PrivacyGuard.
 */
object YazanScreenAgent {

    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val API_REVISION = "2026-05-20"
    private const val MAX_TURNS = 16

    private val VISUAL_KEYWORDS = listOf(
        "ارسم", "رسم", "سياره", "ارنب", "قلب", "ورده", "رسمه", "paint", "ibis", "draw",
        "بيتزا", "مطعم", "منسف", "طلبات", "تقييم", "افضل", "ازكي", "اشهر",
        "ريلز", "فيديو", "صوره", "شوف", "اقرا", "وين", "لون", "لعبه", "بيانو", "tiles"
    )

    private val STOP_LISTENING_PHRASES = setOf(
        "توقف", "وقف", "اسكت", "خلاص", "كفايه", "يكفي", "خلصنا",
        "انهاء", "انهي", "اقفل الاستماع", "سكر الاستماع", "وقف الاستماع",
        "اقفل المايك", "وقف المايك", "سكر المايك", "اطفي المايك",
        "خلاص وقف", "خلاص اسكت", "خلاص شكرا", "شكرا خلاص", "توقف خلاص",
        "توقف الان", "وقف الان", "مع السلامه", "باي", "تصبح علي خير",
        "stop", "stop listening", "quit", "bye"
    )

    fun isStopListeningPhrase(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 42) return false
        val cleaned = ArabicTextNormalizer.normalize(trimmed)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("^(?:يا يزن |يا عقلي |يزن |عقلي |لو سمحت |طيب |تمام )+"), "")
            .replace(Regex("(?: يا يزن| يا عقلي| لو سمحت)+$"), "")
            .trim()
        return cleaned in STOP_LISTENING_PHRASES
    }

    fun normalizedToPx(norm: Int, totalPx: Int): Float {
        val clamped = norm.coerceIn(0, 1000)
        return (clamped / 1000f) * totalPx.coerceAtLeast(1)
    }

    fun needsScreenshot(goal: String, currentPackage: String, nodeCount: Int): Boolean {
        val lowerPkg = currentPackage.lowercase()
        if (lowerPkg.contains("paint") || lowerPkg.contains("draw") || lowerPkg.contains("game") ||
            lowerPkg.contains("tiles") || lowerPkg.contains("camera") || lowerPkg.contains("gallery") ||
            lowerPkg.contains("instagram") || lowerPkg.contains("tiktok") || lowerPkg.contains("youtube") ||
            lowerPkg.contains("talabat")
        ) return true
        val norm = ArabicTextNormalizer.normalize(goal)
        if (VISUAL_KEYWORDS.any { norm.contains(it) }) return true
        return nodeCount < 6
    }

    fun formatTreeSummary(obs: IndexedScreenObservation): String {
        if (obs.blockedReason != null) return "BLOCKED: ${obs.blockedReason}"
        if (obs.nodes.isEmpty()) return "APP: ${obs.packageName}\n(لا توجد عناصر نصية مرئية — اعتمد على الصورة إن توفرت)"
        return buildString {
            append("APP: ${obs.packageName} | UI_NODES (${obs.nodes.size}):\n")
            for (n in obs.nodes.take(65)) {
                append("[${n.index}] ${n.role} (${n.normCenterX},${n.normCenterY}) \"${n.label.take(60)}\"\n")
            }
        }.trim()
    }

    fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val fenceStart = trimmed.indexOf("```")
        if (fenceStart >= 0) {
            val afterFence = trimmed.indexOf('\n', fenceStart)
            val fenceEnd = trimmed.indexOf("```", (if (afterFence >= 0) afterFence else fenceStart + 3))
            if (afterFence >= 0 && fenceEnd > afterFence) {
                val inner = trimmed.substring(afterFence + 1, fenceEnd).trim()
                if (inner.startsWith("{")) return inner
            }
        }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else null
    }

    fun parseAgentTurnJson(rawText: String): ScreenAgentTurn? {
        val jsonStr = extractJsonObject(rawText) ?: return null
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val heard = root.optString("heard_ar", "").trim()
        val status = root.optString("status_ar", "").trim()
        val needShot = root.optBoolean("need_screenshot", false)
        val arr = root.optJSONArray("actions") ?: JSONArray()
        val parsedActions = mutableListOf<ScreenAgentAction>()

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            when (o.optString("type").trim().lowercase()) {
                "tap" -> parsedActions.add(
                    ScreenAgentAction.Tap(
                        o.optInt("x", 500),
                        o.optInt("y", 500),
                        o.optString("label", "").trim()
                    )
                )
                "double_tap" -> parsedActions.add(ScreenAgentAction.DoubleTap(o.optInt("x", 500), o.optInt("y", 500)))
                "long_press" -> parsedActions.add(ScreenAgentAction.LongPress(o.optInt("x", 500), o.optInt("y", 500)))
                "swipe" -> parsedActions.add(
                    ScreenAgentAction.Swipe(
                        o.optInt("x1", 500),
                        o.optInt("y1", 720),
                        o.optInt("x2", 500),
                        o.optInt("y2", 260),
                        o.optLong("duration_ms", 260L).coerceIn(120L, 1_500L)
                    )
                )
                "draw_paths", "draw" -> {
                    val strokesArr = o.optJSONArray("strokes") ?: continue
                    val strokes = mutableListOf<List<Pair<Int, Int>>>()
                    for (s in 0 until strokesArr.length()) {
                        val ptsArr = strokesArr.optJSONArray(s) ?: continue
                        val pts = mutableListOf<Pair<Int, Int>>()
                        for (p in 0 until ptsArr.length()) {
                            val pair = ptsArr.optJSONArray(p) ?: continue
                            if (pair.length() >= 2) {
                                pts.add(pair.optInt(0).coerceIn(0, 1000) to pair.optInt(1).coerceIn(0, 1000))
                            }
                        }
                        if (pts.size >= 2) strokes.add(pts)
                    }
                    if (strokes.isNotEmpty()) {
                        parsedActions.add(
                            ScreenAgentAction.DrawPaths(
                                strokes = strokes.take(28),
                                strokeDurationMs = o.optLong("stroke_duration_ms", 500L).coerceIn(180L, 2_200L)
                            )
                        )
                    }
                }
                "click_node" -> parsedActions.add(ScreenAgentAction.ClickNode(o.optInt("index", -1)))
                "type_text" -> parsedActions.add(
                    ScreenAgentAction.TypeText(
                        text = o.optString("text", ""),
                        nodeIndex = if (o.has("index") && !o.isNull("index")) o.optInt("index") else null,
                        submit = o.optBoolean("submit", true)
                    )
                )
                "open_app" -> {
                    val name = o.optString("app", o.optString("app_name", "")).trim()
                    if (name.isNotEmpty()) parsedActions.add(ScreenAgentAction.OpenApp(name))
                }
                "navigate" -> {
                    val act = o.optString("action", "back").trim().lowercase()
                    parsedActions.add(ScreenAgentAction.Navigate(act))
                }
                "flashlight" -> parsedActions.add(ScreenAgentAction.Flashlight(o.optBoolean("enabled", false)))
                "set_volume" -> parsedActions.add(
                    ScreenAgentAction.SetVolume(
                        stream = o.optString("stream", "media"),
                        percent = if (o.has("percent") && !o.isNull("percent")) o.optInt("percent") else null,
                        delta = if (o.has("delta") && !o.isNull("delta")) o.optInt("delta") else null
                    )
                )
                "set_sound_mode" -> parsedActions.add(ScreenAgentAction.SetSoundMode(o.optString("mode", "normal")))
                "set_brightness" -> parsedActions.add(
                    ScreenAgentAction.SetBrightness(
                        percent = if (o.has("percent") && !o.isNull("percent")) o.optInt("percent") else null,
                        auto = if (o.has("auto") && !o.isNull("auto")) o.optBoolean("auto") else null
                    )
                )
                "open_settings" -> parsedActions.add(ScreenAgentAction.OpenSettings(o.optString("section", "general")))
                "search_memory" -> parsedActions.add(ScreenAgentAction.SearchMemory(o.optString("query", "")))
                "save_memory" -> parsedActions.add(
                    ScreenAgentAction.SaveMemory(o.optString("title", ""), o.optString("content", ""))
                )
                "wait" -> parsedActions.add(ScreenAgentAction.Wait(o.optLong("ms", 650L).coerceIn(150L, 4_000L)))
                "done" -> parsedActions.add(ScreenAgentAction.Done(o.optString("reply_ar", "تم ✓").trim()))
            }
        }
        return ScreenAgentTurn(heard, status, needShot, parsedActions)
    }

    suspend fun runAutonomousTask(
        context: Context,
        service: MindAccessibilityService,
        settings: AppSettingsState,
        dao: MindDao,
        repo: MindRepository,
        initialTextGoal: String? = null,
        initialAudioWav: ByteArray? = null,
        cancelFlag: AtomicBoolean,
        overlay: FloatingOrbOverlay?,
        speakFinalReply: Boolean = true,
        autoHideDoneOverlay: Boolean = true,
        onStopSessionRequested: (() -> Unit)? = null
    ): Result<String> {
        val doneAutoHide = if (autoHideDoneOverlay) 4_000L else null
        if (settings.geminiApiKey.isBlank()) {
            val msg = "أضف مفتاح Gemini API من الإعدادات أولاً"
            overlay?.updateState(OrbVisualState.ERROR, msg, autoHideMs = 4_000L)
            return Result.failure(IllegalStateException(msg))
        }

        // Fast 0ms local shortcut for unambiguous text commands
        if (!initialTextGoal.isNullOrBlank() && initialAudioWav == null) {
            val directCtrl = DeviceControlHelper.extractDirectDeviceAction(initialTextGoal)
            if (directCtrl != null) {
                val res = withContext(Dispatchers.Main) { DeviceControlHelper.executeDirectAction(context, directCtrl) }
                val msg = res.getOrElse { it.message ?: "تعذر التنفيذ" }
                overlay?.updateState(if (res.isSuccess) OrbVisualState.DONE else OrbVisualState.ERROR, msg, autoHideMs = 3_000L)
                if (speakFinalReply) speakShort(settings, msg, cancelFlag)
                return res
            }
            val directApp = AppIntegrationHelper.extractDirectOpenAppQuery(initialTextGoal)
            if (directApp != null) {
                val res = withContext(Dispatchers.Main) { AppIntegrationHelper.launchByNameOrPackage(context, directApp) }
                if (res.isSuccess) {
                    val msg = res.getOrThrow()
                    overlay?.updateState(OrbVisualState.DONE, msg, autoHideMs = 3_000L)
                    if (speakFinalReply) speakShort(settings, msg, cancelFlag)
                    return res
                }
            }
        }

        var goalText = initialTextGoal?.trim().orEmpty()
        var pendingAudio = initialAudioWav
        var forceScreenshotNext = false
        val historyNotes = mutableListOf<String>()
        val memoryContext = mutableListOf<String>()
        var lastReply = "تم التنفيذ ✓"

        try {
            for (turnIdx in 1..MAX_TURNS) {
                if (cancelFlag.get()) {
                    overlay?.updateState(OrbVisualState.IDLE, "تم الإيقاف", autoHideMs = 2_000L)
                    return Result.success("تم الإيقاف")
                }

                overlay?.updateState(
                    OrbVisualState.THINKING,
                    if (turnIdx == 1 && pendingAudio != null) "يفهم كلامك..." else "يحلّل الشاشة (${turnIdx}/$MAX_TURNS)..."
                )

                val prelimObs = service.captureIndexedScreenTree()
                val includeShot = settings.screenAgentVisionEnabled && (
                    forceScreenshotNext ||
                        turnIdx == 1 && pendingAudio != null ||
                        needsScreenshot(goalText, prelimObs.packageName, prelimObs.nodes.size)
                    )
                forceScreenshotNext = false

                val shotB64 = if (includeShot && prelimObs.blockedReason == null) {
                    service.captureScreenshotJpegBase64(maxWidthPx = 720, quality = 60)
                } else null

                val obs = prelimObs.copy(screenshotJpegBase64 = shotB64)
                val promptText = buildTurnPrompt(
                    goal = goalText,
                    hasAudio = pendingAudio != null,
                    turnIndex = turnIdx,
                    obs = obs,
                    historyNotes = historyNotes,
                    memoryNotes = memoryContext,
                    settings = settings
                )

                val rawResp = callGeminiMultimodal(
                    apiKey = settings.geminiApiKey,
                    model = settings.geminiModel.ifBlank { AppSettingsState.DEFAULT_GEMINI_MODEL },
                    systemPrompt = buildSystemPrompt(settings),
                    promptText = promptText,
                    screenshotJpegB64 = obs.screenshotJpegBase64,
                    audioWavBytes = pendingAudio
                )
                pendingAudio = null // audio only sent on turn 1

                val respStr = when (rawResp) {
                    is AiOutcome.Error -> {
                        overlay?.updateState(OrbVisualState.ERROR, rawResp.messageAr, autoHideMs = 4_500L)
                        if (speakFinalReply) speakShort(settings, rawResp.messageAr, cancelFlag)
                        return Result.failure(IllegalStateException(rawResp.messageAr))
                    }
                    is AiOutcome.Success -> rawResp.value
                }

                val parsed = parseAgentTurnJson(respStr)
                if (parsed == null) {
                    Log.w("YazanAgent", "Unparseable JSON response: ${respStr.take(260)}")
                    lastReply = respStr.take(180).ifBlank { "لم أفهم خطة التنفيذ." }
                    overlay?.updateState(OrbVisualState.DONE, lastReply, autoHideMs = 4_000L)
                    if (speakFinalReply) speakShort(settings, lastReply, cancelFlag)
                    return Result.success(lastReply)
                }

                if (parsed.heardAr.isNotBlank() && goalText.isBlank()) {
                    goalText = parsed.heardAr
                    overlay?.updateState(OrbVisualState.THINKING, "«${parsed.heardAr}»")
                    Log.d("YazanAgent", "Heard via Gemini Audio: $goalText")
                    if (turnIdx == 1 && onStopSessionRequested != null && isStopListeningPhrase(parsed.heardAr)) {
                        onStopSessionRequested()
                        val bye = "تم إيقاف الاستماع"
                        overlay?.updateState(OrbVisualState.IDLE, bye, autoHideMs = 2_200L)
                        return Result.success(bye)
                    }
                }
                if (parsed.statusAr.isNotBlank()) {
                    overlay?.updateState(OrbVisualState.ACTING, parsed.statusAr)
                }
                if (parsed.needScreenshot) {
                    forceScreenshotNext = true
                }

                if (parsed.actions.isEmpty()) {
                    val doneMsg = parsed.statusAr.ifBlank { "تم ✓" }
                    overlay?.updateState(OrbVisualState.DONE, doneMsg, autoHideMs = doneAutoHide)
                    if (speakFinalReply) speakShort(settings, doneMsg, cancelFlag)
                    return Result.success(doneMsg)
                }

                var finished = false
                for (action in parsed.actions) {
                    if (cancelFlag.get()) break
                    when (action) {
                        is ScreenAgentAction.Done -> {
                            lastReply = action.replyAr.ifBlank { "تم ✓" }
                            overlay?.updateState(OrbVisualState.DONE, lastReply, autoHideMs = doneAutoHide)
                            if (speakFinalReply) speakShort(settings, lastReply, cancelFlag)
                            finished = true
                            break
                        }
                        is ScreenAgentAction.Wait -> {
                            delay(action.ms)
                            historyNotes.add("wait(${action.ms}ms)")
                        }
                        is ScreenAgentAction.Tap -> {
                            val px = normalizedToPx(action.xNorm, obs.screenWidth)
                            val py = normalizedToPx(action.yNorm, obs.screenHeight)
                            overlay?.updateState(OrbVisualState.ACTING, action.label.ifBlank { "يضغط على الشاشة" })
                            overlay?.animateTap(px, py)
                            val r = service.dispatchTapPx(px, py)
                            historyNotes.add("tap(${action.xNorm},${action.yNorm}) -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(240L)
                        }
                        is ScreenAgentAction.DoubleTap -> {
                            val px = normalizedToPx(action.xNorm, obs.screenWidth)
                            val py = normalizedToPx(action.yNorm, obs.screenHeight)
                            overlay?.animateTap(px, py)
                            val r = service.dispatchDoubleTapPx(px, py)
                            historyNotes.add("double_tap(${action.xNorm},${action.yNorm}) -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(220L)
                        }
                        is ScreenAgentAction.LongPress -> {
                            val px = normalizedToPx(action.xNorm, obs.screenWidth)
                            val py = normalizedToPx(action.yNorm, obs.screenHeight)
                            overlay?.animateTap(px, py)
                            val r = service.dispatchLongPressPx(px, py)
                            historyNotes.add("long_press(${action.xNorm},${action.yNorm}) -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(260L)
                        }
                        is ScreenAgentAction.Swipe -> {
                            val sx = normalizedToPx(action.x1, obs.screenWidth)
                            val sy = normalizedToPx(action.y1, obs.screenHeight)
                            val ex = normalizedToPx(action.x2, obs.screenWidth)
                            val ey = normalizedToPx(action.y2, obs.screenHeight)
                            overlay?.updateState(OrbVisualState.ACTING, "يمرّر الشاشة")
                            overlay?.animateSwipe(sx, sy, ex, ey, action.durationMs)
                            val r = service.dispatchSwipePx(sx, sy, ex, ey, action.durationMs)
                            historyNotes.add("swipe -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(280L)
                        }
                        is ScreenAgentAction.DrawPaths -> {
                            overlay?.updateState(OrbVisualState.ACTING, "يرسم على الشاشة (${action.strokes.size})")
                            var okCount = 0
                            for (stroke in action.strokes) {
                                if (cancelFlag.get()) break
                                val ptsPx = stroke.map { (nx, ny) ->
                                    normalizedToPx(nx, obs.screenWidth) to normalizedToPx(ny, obs.screenHeight)
                                }
                                overlay?.animatePath(ptsPx, action.strokeDurationMs)
                                val r = service.dispatchDrawPathPx(ptsPx, action.strokeDurationMs)
                                if (r.isSuccess) okCount++
                                delay(90L)
                            }
                            historyNotes.add("draw_paths($okCount/${action.strokes.size})")
                        }
                        is ScreenAgentAction.ClickNode -> {
                            val lbl = obs.nodes.firstOrNull { it.index == action.nodeIndex }?.label.orEmpty()
                            overlay?.updateState(OrbVisualState.ACTING, "يضغط: ${lbl.take(20).ifBlank { "#${action.nodeIndex}" }}")
                            val nodeInfo = obs.nodes.firstOrNull { it.index == action.nodeIndex }
                            if (nodeInfo != null) {
                                overlay?.animateTap(
                                    normalizedToPx(nodeInfo.normCenterX, obs.screenWidth),
                                    normalizedToPx(nodeInfo.normCenterY, obs.screenHeight)
                                )
                            }
                            val r = service.clickNodeByIndex(action.nodeIndex)
                            historyNotes.add("click_node(${action.nodeIndex}) -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(260L)
                        }
                        is ScreenAgentAction.TypeText -> {
                            overlay?.updateState(OrbVisualState.ACTING, "يكتب: ${action.text.take(20)}")
                            val r = service.typeIntoNodeOrFocus(action.text, action.nodeIndex, action.submit)
                            historyNotes.add("type_text('${action.text.take(20)}') -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(340L)
                        }
                        is ScreenAgentAction.OpenApp -> {
                            overlay?.updateState(OrbVisualState.ACTING, "يفتح ${action.appName}")
                            val r = withContext(Dispatchers.Main) {
                                AppIntegrationHelper.launchByNameOrPackage(context, action.appName)
                            }
                            historyNotes.add("open_app(${action.appName}) -> ${r.getOrElse { it.message }}")
                            delay(1_100L) // give app time to draw its first frame
                        }
                        is ScreenAgentAction.Navigate -> {
                            overlay?.updateState(OrbVisualState.ACTING, "تنقّل: ${action.action}")
                            val r = MindAccessibilityService.performGlobalNavigation(action.action)
                            historyNotes.add("navigate(${action.action}) -> ${if (r.isSuccess) "ok" else r.exceptionOrNull()?.message}")
                            delay(420L)
                        }
                        is ScreenAgentAction.Flashlight -> {
                            val r = DeviceControlHelper.setFlashlight(context, action.enabled)
                            historyNotes.add("flashlight(${action.enabled}) -> ${r.getOrElse { it.message }}")
                        }
                        is ScreenAgentAction.SetVolume -> {
                            val r = DeviceControlHelper.setVolume(context, action.stream, action.percent, action.delta)
                            historyNotes.add("set_volume -> ${r.getOrElse { it.message }}")
                        }
                        is ScreenAgentAction.SetSoundMode -> {
                            val r = DeviceControlHelper.setSoundMode(context, action.mode)
                            historyNotes.add("set_sound_mode(${action.mode}) -> ${r.getOrElse { it.message }}")
                        }
                        is ScreenAgentAction.SetBrightness -> {
                            val r = DeviceControlHelper.setBrightness(context, action.percent, action.auto)
                            historyNotes.add("set_brightness -> ${r.getOrElse { it.message }}")
                        }
                        is ScreenAgentAction.OpenSettings -> {
                            val r = DeviceControlHelper.openSystemSettings(context, action.section)
                            historyNotes.add("open_settings(${action.section}) -> ${r.getOrElse { it.message }}")
                            delay(700L)
                        }
                        is ScreenAgentAction.SearchMemory -> {
                            val chunks = dao.getAllChunks()
                            val hits = LocalRetriever.retrieve(action.query, chunks, topK = 5)
                            val mem = if (hits.isEmpty()) "لا نتائج في الذاكرة لـ ${action.query}"
                            else hits.joinToString("\n") { "${it.chunk.title}: ${it.chunk.content.take(260)}" }
                            memoryContext.add(mem)
                            historyNotes.add("search_memory(${action.query}) -> ${hits.size} hits")
                        }
                        is ScreenAgentAction.SaveMemory -> {
                            val saved = repo.addTextKnowledgeSmart(
                                title = action.title,
                                content = action.content,
                                collectionId = 1L,
                                sourceType = SourceType.CHAT_SAVE,
                                autoOrganize = true,
                                allowAutoCategorize = true
                            )
                            historyNotes.add("save_memory -> ${saved.statusMessageAr}")
                        }
                    }
                }

                if (finished) return Result.success(lastReply)
            }

            lastReply = "وصلت للحد الأقصى للخطوات — أخبرني إذا تريدني أن أكمل."
            overlay?.updateState(OrbVisualState.DONE, lastReply, autoHideMs = doneAutoHide)
            if (speakFinalReply) speakShort(settings, lastReply, cancelFlag)
            return Result.success(lastReply)
        } catch (ce: CancellationException) {
            overlay?.updateState(OrbVisualState.IDLE, null)
            throw ce
        } catch (e: Exception) {
            Log.e("YazanAgent", "Autonomous loop failed", e)
            val err = e.message ?: "حدث خطأ غير متوقع"
            overlay?.updateState(OrbVisualState.ERROR, err, autoHideMs = 4_500L)
            return Result.failure(e)
        }
    }

    private fun buildSystemPrompt(settings: AppSettingsState): String {
        val name = settings.assistantName.ifBlank { "يزن" }
        val user = settings.userName.trim().takeIf { it.isNotBlank() }?.let { "اسم المستخدم: $it." }.orEmpty()
        return """
            أنت "$name"، وكيل ذكاء اصطناعي بصري سريع يتحكم فعلياً بهاتف أندرويد مباشرة مثل Piaaz وأقوى، ولديك وصول لذاكرة المستخدم الشخصية. $user
            قواعدك الصارمة:
            1) أعد كائن JSON واحداً فقط بدون أي شرح خارجه:
            {"heard_ar":"ما سمعته من المستخدم إن كان هناك صوت","status_ar":"وصف قصير بالعربية للخطوة الحالية","need_screenshot":false,"actions":[...]}
            2) كل الإحداثيات مُطبّعة من 0 إلى 1000 (x=0 يسار، x=1000 يمين، y=0 أعلى، y=1000 أسفل).
            3) الأنواع المسموحة داخل "actions":
               - {"type":"open_app","app":"اسم التطبيق أو الحزمة"} (مثال: instagram, talabat, whatsapp, ibispaint, محاسبي AI, معرضي, مشغّلي, وِرد, AntiGem)
               - {"type":"click_node","index":0} (استخدمه إن كان العنصر موجوداً في قائمة UI_NODES لأنه الأدق!)
               - {"type":"tap","x":500,"y":500,"label":"وصف"} (للأزرار/الألعاب/الصور غير المذكورة في UI_NODES)
               - {"type":"double_tap","x":500,"y":500}
               - {"type":"long_press","x":500,"y":500}
               - {"type":"swipe","x1":500,"y1":780,"x2":500,"y2":220,"duration_ms":250} (للتمرير/تقليب ريلز)
               - {"type":"draw_paths","stroke_duration_ms":450,"strokes":[[[400,400],[500,300],[600,400]], ...]} (للرسم الحر المتعدد الضربات على لوحة الرسم مباشرة في خطوة واحدة!)
               - {"type":"type_text","index":2,"text":"النص","submit":true}
               - {"type":"navigate","action":"back|home|recents|notifications|quick_settings|lock_screen|screenshot"}
               - {"type":"flashlight","enabled":true}
               - {"type":"set_volume","stream":"media|ring|alarm","percent":80}
               - {"type":"set_sound_mode","mode":"normal|vibrate|silent|dnd_on|dnd_off"}
               - {"type":"set_brightness","percent":70}
               - {"type":"open_settings","section":"wifi|bluetooth|display|sound|battery|apps|location|accessibility"}
               - {"type":"search_memory","query":"كلمة البحث"}
               - {"type":"save_memory","title":"عنوان","content":"معلومة"}
               - {"type":"wait","ms":700}
               - {"type":"done","reply_ar":"رد عربي طبيعي مختصر للمستخدم"}
            4) السرعة الذكية: يمكنك تجميع عدة خطوات واضحة في مصفوفة واحدة (مثل: فتح تطبيق ثم انتظار، أو تقليب 3 ريلز متتالية، أو رسم شكل كامل بعدة strokes).
            5) الأوامر القصيرة المتواصلة باللهجة العربية/اليمنية: "ارجع"=navigate("back")، "اخرج"/"الهوم"=navigate("home")، "انزل"=swipe لأسفل، "اطلع"=swipe لأعلى، "ادخل"=اضغط على العنصر الرئيسي أو الأول الواضح على الشاشة. وإذا قال المستخدم كلمة إيقاف مثل "توقف"/"خلاص"/"اسكت" فأعد {"type":"done","reply_ar":"حاضر"} فوراً.
            6) إن كان السؤال معرفياً/شخصياً ولا يحتاج لمس الشاشة، ابحث في الذاكرة إن لزم أو أجب فوراً بـ {"type":"done","reply_ar":"..."}.
            7) لا تلمس التطبيقات البنكية أو كلمات السر أبداً.
        """.trimIndent()
    }

    private fun buildTurnPrompt(
        goal: String,
        hasAudio: Boolean,
        turnIndex: Int,
        obs: IndexedScreenObservation,
        historyNotes: List<String>,
        memoryNotes: List<String>,
        settings: AppSettingsState
    ): String = buildString {
        if (hasAudio) {
            append("استمع إلى المقطع الصوتي المرفق (لهجة عربية/يمنية)، اكتب ما قاله المستخدم في heard_ar، ونفّذ طلبه فوراً!\n")
        } else {
            append("الهدف المطلوب: $goal\n")
        }
        append("الخطوة الحالية: $turnIndex/$MAX_TURNS\n")
        append(formatTreeSummary(obs)).append("\n")
        if (historyNotes.isNotEmpty()) {
            append("الخطوات السابقة:\n")
            historyNotes.takeLast(8).forEach { append("- $it\n") }
        }
        if (memoryNotes.isNotEmpty()) {
            append("نتائج من ذاكرة ${settings.assistantName}:\n")
            memoryNotes.takeLast(3).forEach { append("$it\n") }
        }
        append("أعد كائن JSON فقط الآن.")
    }

    private suspend fun callGeminiMultimodal(
        apiKey: String,
        model: String,
        systemPrompt: String,
        promptText: String,
        screenshotJpegB64: String?,
        audioWavBytes: ByteArray?
    ): AiOutcome<String> = withContext(Dispatchers.IO) {
        val input = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", promptText))
            if (audioWavBytes != null && audioWavBytes.isNotEmpty()) {
                put(
                    JSONObject()
                        .put("type", "audio")
                        .put("data", Base64.encodeToString(audioWavBytes, Base64.NO_WRAP))
                        .put("mime_type", "audio/wav")
                )
            }
            if (!screenshotJpegB64.isNullOrBlank()) {
                put(
                    JSONObject()
                        .put("type", "image")
                        .put("data", screenshotJpegB64)
                        .put("mime_type", "image/jpeg")
                )
            }
        }
        val payload = JSONObject()
            .put("model", model)
            .put("store", false)
            .put("system_instruction", systemPrompt)
            .put("input", input)

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 35_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
                setRequestProperty("Api-Revision", API_REVISION)
            }
            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } } ?: ""
            if (code in 200..299) {
                val out = GeminiResponseParser.extractOutputText(text)
                    ?: return@withContext AiOutcome.Error("استجابة فارغة من Gemini")
                AiOutcome.Success(out)
            } else {
                AiOutcome.Error(GeminiResponseParser.mapHttpErrorAr("Gemini", code, text))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AiOutcome.Error("تعذر الاتصال بـ Gemini: ${e.message ?: "تحقق من الإنترنت"}")
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun speakShort(settings: AppSettingsState, text: String, cancelFlag: AtomicBoolean) {
        val modelId = settings.voiceEngine.modelId ?: return
        if (settings.voiceEngine == VoiceEngine.DEVICE || settings.geminiApiKey.isBlank()) return
        val clean = GeminiResponseParser.cleanTextForSpeech(text, maxChars = 420)
        if (clean.isEmpty()) return
        runCatching {
            GeminiTtsClient.streamAndPlay(
                apiKey = settings.geminiApiKey,
                modelName = modelId,
                text = clean,
                voiceName = settings.geminiTtsVoice,
                style = settings.geminiTtsStyle,
                cancelled = cancelFlag
            )
        }
    }
}
