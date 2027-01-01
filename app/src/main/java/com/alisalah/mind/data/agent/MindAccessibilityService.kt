package com.alisalah.mind.data.agent

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.alisalah.mind.MainActivity
import com.alisalah.mind.MindApp
import com.alisalah.mind.data.niko.NikoVoiceService
import com.alisalah.mind.data.niko.PrivacyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class ScreenSnapshot(
    val packageName: String,
    val blockedReason: String? = null,
    val lines: List<String> = emptyList()
)

class MindAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var orbOverlay: FloatingOrbOverlay? = null
    private var activeTaskJob: Job? = null
    private var activeCancelFlag = AtomicBoolean(false)
    private var activeRecordStopFlag = AtomicBoolean(false)
    private var isListeningVoice = false
    private val indexedNodeCache = java.util.concurrent.ConcurrentHashMap<Int, AccessibilityNodeInfo>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null) {
            orbOverlay = FloatingOrbOverlay(
                context = this,
                windowManager = wm,
                onOrbTapped = { handleOrbTap() },
                onOrbLongPressed = {
                    val i = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    runCatching { startActivity(i) }
                },
                onStopTapped = { stopActiveTask(showToast = true) }
            )
            applyOrbVisibilityFromSettings()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        stopActiveTask(showToast = false)
    }

    override fun onDestroy() {
        stopActiveTask(showToast = false)
        orbOverlay?.hide()
        orbOverlay = null
        indexedNodeCache.clear()
        serviceScope.cancel()
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    private fun applyOrbVisibilityFromSettings() {
        val app = application as? MindApp ?: return
        val enabled = app.settingsStore.load().floatingOrbEnabled
        if (enabled) orbOverlay?.show() else orbOverlay?.hide()
    }

    private fun handleOrbTap() {
        // If currently recording speech -> finish recording right now and send immediately!
        if (isListeningVoice) {
            activeRecordStopFlag.set(true)
            orbOverlay?.updateState(OrbVisualState.THINKING, "يحلّل كلامك...")
            return
        }
        // If currently executing an agent task -> cancel it immediately (barge-in stop)!
        if (activeTaskJob?.isActive == true) {
            stopActiveTask(showToast = true)
            return
        }
        startOrbVoiceTask()
    }

    private fun stopActiveTask(showToast: Boolean) {
        activeRecordStopFlag.set(true)
        activeCancelFlag.set(true)
        OrbMicCaptureService.endSession()
        activeTaskJob?.cancel()
        activeTaskJob = null
        isListeningVoice = false
        if (showToast) {
            orbOverlay?.updateState(OrbVisualState.IDLE, "تم الإيقاف", autoHideMs = 1_800L)
        } else {
            orbOverlay?.updateState(OrbVisualState.IDLE, null)
        }
    }

    private fun startOrbVoiceTask() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            orbOverlay?.updateState(OrbVisualState.ERROR, "افتح عقلي لمنح إذن الميكروفون", autoHideMs = 3_500L)
            return
        }
        val app = application as? MindApp ?: return
        val initialSettings = app.settingsStore.load()
        if (initialSettings.geminiApiKey.isBlank()) {
            orbOverlay?.updateState(OrbVisualState.ERROR, "أضف مفتاح Gemini API من الإعدادات", autoHideMs = 3_500L)
            return
        }

        stopActiveTask(showToast = false)
        val cancelFlag = AtomicBoolean(false)
        activeCancelFlag = cancelFlag
        val continuous = initialSettings.continuousOrbListening

        orbOverlay?.updateState(
            OrbVisualState.LISTENING,
            if (continuous) "أسمعك متواصلاً... (قل أمرك أو ■)" else "أسمعك... (اضغط للإرسال)"
        )

        activeTaskJob = serviceScope.launch {
            var pausedNiko = false
            var startedMicFgs = false
            try {
                // Pause 24/7 SpeechRecognizer once for the whole session so AudioRecord is never silenced
                pausedNiko = NikoVoiceService.pauseForExternalCapture()
                if (cancelFlag.get()) return@launch

                val hasActiveMicContext = NikoVoiceService.isRunning.value || MainActivity.isInForeground
                if (!hasActiveMicContext) {
                    startedMicFgs = OrbMicCaptureService.ensureForegroundSession(
                        context = this@MindAccessibilityService,
                        continuous = continuous
                    )
                }

                var turnCount = 0
                var consecutiveSilentTimeouts = 0
                val stopByVoice = AtomicBoolean(false)

                while (!cancelFlag.get()) {
                    val settings = app.settingsStore.load()
                    if (settings.geminiApiKey.isBlank()) {
                        orbOverlay?.updateState(OrbVisualState.ERROR, "أضف مفتاح Gemini API من الإعدادات", autoHideMs = 3_500L)
                        break
                    }
                    val recStop = AtomicBoolean(false)
                    activeRecordStopFlag = recStop
                    isListeningVoice = true
                    turnCount++

                    val listenHint = when {
                        turnCount > 1 -> "أسمعك... (أمر جديد؟)"
                        continuous -> "أسمعك متواصلاً... (قل أمرك أو ■)"
                        else -> "أسمعك... (اضغط للإرسال)"
                    }
                    orbOverlay?.updateState(OrbVisualState.LISTENING, listenHint)

                    val wavRes = if (startedMicFgs) {
                        OrbMicCaptureService.recordUtteranceInSession(
                            stopSignal = recStop,
                            notifStatus = if (continuous) "استماع متواصل — قل أمرك أو «توقف»" else "أسمعك الآن — قل أمرك",
                            onAmplitude = { amp -> orbOverlay?.setMicAmplitude(amp) },
                            onStatus = { msg -> orbOverlay?.updateState(OrbVisualState.LISTENING, msg) }
                        )
                    } else {
                        AudioCaptureHelper.recordUtteranceWav(
                            stopSignal = recStop,
                            onAmplitude = { amp -> orbOverlay?.setMicAmplitude(amp) },
                            onStatus = { msg -> orbOverlay?.updateState(OrbVisualState.LISTENING, msg) }
                        )
                    }
                    isListeningVoice = false
                    if (cancelFlag.get()) break

                    val err = wavRes.exceptionOrNull()
                    if (err != null) {
                        if (continuous && err is NoSpeechTimeoutException) {
                            consecutiveSilentTimeouts++
                            if (consecutiveSilentTimeouts < MAX_CONTINUOUS_SILENT_TIMEOUTS) {
                                delay(180L)
                                continue
                            }
                            orbOverlay?.updateState(
                                OrbVisualState.IDLE,
                                "توقف الاستماع تلقائياً لعدم وجود صوت",
                                autoHideMs = 3_000L
                            )
                        } else {
                            orbOverlay?.updateState(
                                OrbVisualState.ERROR,
                                err.message ?: "لم أسمع صوتاً",
                                autoHideMs = 4_200L
                            )
                        }
                        break
                    }

                    consecutiveSilentTimeouts = 0
                    val wav = wavRes.getOrThrow()
                    if (startedMicFgs) {
                        OrbMicCaptureService.updateSessionStatus("ينفّذ طلبك...")
                    }

                    val agentRes = YazanScreenAgent.runAutonomousTask(
                        context = this@MindAccessibilityService,
                        service = this@MindAccessibilityService,
                        settings = settings,
                        dao = app.database.mindDao(),
                        repo = app.repository,
                        initialAudioWav = wav,
                        cancelFlag = cancelFlag,
                        overlay = orbOverlay,
                        speakFinalReply = settings.voiceAutoSpeakReply,
                        autoHideDoneOverlay = !continuous,
                        onStopSessionRequested = { stopByVoice.set(true) }
                    )

                    if (cancelFlag.get() || stopByVoice.get() || !continuous || !settings.continuousOrbListening) {
                        break
                    }
                    if (agentRes.isFailure) {
                        break
                    }
                    // Brief pause so TTS finishes echoing (or user reads the status pill) before reopening mic
                    delay(if (settings.voiceAutoSpeakReply && settings.canUseGeminiTts) 300L else 650L)
                }
            } finally {
                isListeningVoice = false
                if (startedMicFgs) {
                    OrbMicCaptureService.endSession()
                }
                if (pausedNiko) {
                    NikoVoiceService.resumeAfterExternalCapture()
                }
            }
        }
    }

    private fun startTextGoalTask(goal: String) {
        val clean = goal.trim()
        if (clean.isEmpty()) return
        val app = application as? MindApp ?: return
        val settings = app.settingsStore.load()

        stopActiveTask(showToast = false)
        val cancelFlag = AtomicBoolean(false)
        activeCancelFlag = cancelFlag
        orbOverlay?.show()
        orbOverlay?.updateState(OrbVisualState.THINKING, "يبدأ: ${clean.take(24)}")

        activeTaskJob = serviceScope.launch {
            YazanScreenAgent.runAutonomousTask(
                context = this@MindAccessibilityService,
                service = this@MindAccessibilityService,
                settings = settings,
                dao = app.database.mindDao(),
                repo = app.repository,
                initialTextGoal = clean,
                cancelFlag = cancelFlag,
                overlay = orbOverlay,
                speakFinalReply = settings.voiceAutoSpeakReply
            )
        }
    }

    fun captureIndexedScreenTree(): IndexedScreenObservation {
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(1)
        val sh = dm.heightPixels.coerceAtLeast(1)
        val root = rootInActiveWindow ?: return IndexedScreenObservation(
            packageName = "",
            blockedReason = "لا توجد نافذة نشطة حالياً.",
            screenWidth = sw,
            screenHeight = sh
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(pkg)) {
            return IndexedScreenObservation(
                packageName = pkg,
                blockedReason = "تم حظر قراءة/التحكم في هذا التطبيق لحماية خصوصيتك (تطبيق بنكي أو محفظة أو كلمات سر).",
                screenWidth = sw,
                screenHeight = sh
            )
        }
        indexedNodeCache.clear()
        val nodes = mutableListOf<IndexedUiNode>()
        val rect = Rect()
        collectIndexedNodes(root, nodes, rect, sw, sh, depth = 0, maxItems = 75)
        return IndexedScreenObservation(
            packageName = pkg,
            screenWidth = sw,
            screenHeight = sh,
            nodes = nodes
        )
    }

    private fun collectIndexedNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<IndexedUiNode>,
        rect: Rect,
        sw: Int,
        sh: Int,
        depth: Int,
        maxItems: Int
    ) {
        if (node == null || out.size >= maxItems || depth > 22) return
        if (node.isPassword) return
        node.getBoundsInScreen(rect)
        val visible = rect.width() > 6 && rect.height() > 6 && rect.bottom > 0 && rect.top < sh
        val rawText = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim().orEmpty() else ""
        val label = rawText.ifBlank { desc }.ifBlank { hint }
        val isInteractive = node.isClickable || node.isEditable || node.isScrollable

        if (visible && (isInteractive || label.isNotEmpty()) && !PrivacyGuard.containsSensitiveSecret(label)) {
            val idx = out.size
            val cx = ((rect.exactCenterX() / sw) * 1000f).toInt().coerceIn(0, 1000)
            val cy = ((rect.exactCenterY() / sh) * 1000f).toInt().coerceIn(0, 1000)
            val role = when {
                node.isEditable -> "INPUT"
                node.isClickable -> "BTN"
                node.isScrollable -> "SCROLL"
                else -> "TEXT"
            }
            if (isInteractive || label.length in 1..120) {
                indexedNodeCache[idx] = node
                out.add(
                    IndexedUiNode(
                        index = idx,
                        label = label.ifBlank { role },
                        role = role,
                        normCenterX = cx,
                        normCenterY = cy,
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        scrollable = node.isScrollable
                    )
                )
            }
        }
        for (i in 0 until node.childCount) {
            collectIndexedNodes(node.getChild(i), out, rect, sw, sh, depth + 1, maxItems)
        }
    }

    suspend fun captureScreenshotJpegBase64(maxWidthPx: Int = 720, quality: Int = 60): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val activePkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(activePkg)) return null

        orbOverlay?.setChromeVisibleForScreenshot(false)
        delay(70L)
        return try {
            val bmp = suspendCancellableCoroutine<Bitmap?> { cont ->
                val resumed = AtomicBoolean(false)
                runCatching {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                val hb = screenshot.hardwareBuffer
                                val cs = screenshot.colorSpace
                                val soft = try {
                                    Bitmap.wrapHardwareBuffer(hb, cs)?.copy(Bitmap.Config.ARGB_8888, false)
                                } catch (e: Exception) {
                                    Log.w("MindA11y", "Bitmap copy failed", e)
                                    null
                                } finally {
                                    runCatching { hb.close() }
                                }
                                if (resumed.compareAndSet(false, true)) cont.resume(soft)
                            }

                            override fun onFailure(errorCode: Int) {
                                Log.w("MindA11y", "takeScreenshot failed code=$errorCode")
                                if (resumed.compareAndSet(false, true)) cont.resume(null)
                            }
                        }
                    )
                }.onFailure {
                    Log.w("MindA11y", "takeScreenshot threw", it)
                    if (resumed.compareAndSet(false, true)) cont.resume(null)
                }
            } ?: return null

            withContext(Dispatchers.Default) {
                try {
                    val scaled = if (bmp.width > maxWidthPx) {
                        val ratio = maxWidthPx.toFloat() / bmp.width.toFloat()
                        val targetH = (bmp.height * ratio).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(bmp, maxWidthPx, targetH, true)
                    } else bmp
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(35, 85), out)
                    if (scaled !== bmp) scaled.recycle()
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                } finally {
                    bmp.recycle()
                }
            }
        } finally {
            orbOverlay?.setChromeVisibleForScreenshot(true)
        }
    }

    suspend fun clickNodeByIndex(index: Int): Result<String> {
        val node = indexedNodeCache[index]
            ?: return Result.failure(IllegalStateException("العنصر #$index لم يعد موجوداً."))
        if (node.isPassword) return Result.failure(SecurityException("محظور الضغط على حقل كلمة السر."))
        var cursor: AccessibilityNodeInfo? = node
        var hops = 0
        while (cursor != null && hops < 4) {
            if (cursor.isClickable && cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return Result.success("تم الضغط على العنصر #$index ✓")
            }
            cursor = cursor.parent
            hops++
        }
        val r = Rect()
        node.getBoundsInScreen(r)
        return dispatchTapPx(r.exactCenterX(), r.exactCenterY())
    }

    suspend fun typeIntoNodeOrFocus(text: String, nodeIndex: Int?, submit: Boolean): Result<String> {
        val root = requireSafeRoot().getOrElse { return Result.failure(it) }
        val target = when {
            nodeIndex != null && indexedNodeCache[nodeIndex] != null -> indexedNodeCache[nodeIndex]
            else -> root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && !it.isPassword }
                ?: findFirstEditable(root, 0)
        } ?: return Result.failure(IllegalStateException("لم أجد حقل كتابة غير محمي على الشاشة."))
        if (target.isPassword) return Result.failure(SecurityException("محظور الكتابة في حقول كلمات السر."))

        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        delay(80L)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) return Result.failure(IllegalStateException("تعذر إدخال النص."))
        if (submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            delay(120L)
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return Result.success("تمت كتابة النص ✓")
    }

    suspend fun dispatchTapPx(x: Float, y: Float): Result<String> {
        val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(pkg)) {
            return Result.failure(SecurityException("محظور التفاعل مع هذا التطبيق."))
        }
        val p = Path().apply { moveTo(x.coerceAtLeast(1f), y.coerceAtLeast(1f)) }
        val stroke = GestureDescription.StrokeDescription(p, 0L, 45L)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build(), "tap")
    }

    suspend fun dispatchDoubleTapPx(x: Float, y: Float): Result<String> {
        val r1 = dispatchTapPx(x, y)
        if (r1.isFailure) return r1
        delay(85L)
        return dispatchTapPx(x, y)
    }

    suspend fun dispatchLongPressPx(x: Float, y: Float): Result<String> {
        val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(pkg)) {
            return Result.failure(SecurityException("محظور التفاعل مع هذا التطبيق."))
        }
        val p = Path().apply { moveTo(x.coerceAtLeast(1f), y.coerceAtLeast(1f)) }
        val stroke = GestureDescription.StrokeDescription(p, 0L, 650L)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build(), "long_press")
    }

    suspend fun dispatchSwipePx(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Result<String> {
        return dispatchDrawPathPx(listOf(x1 to y1, x2 to y2), durationMs)
    }

    suspend fun dispatchDrawPathPx(points: List<Pair<Float, Float>>, durationMs: Long): Result<String> {
        val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(pkg)) {
            return Result.failure(SecurityException("محظور الرسم/السحب في هذا التطبيق."))
        }
        if (points.size < 2) return Result.failure(IllegalArgumentException("يلزم نقطتان على الأقل."))
        val path = Path().apply {
            moveTo(points.first().first.coerceAtLeast(1f), points.first().second.coerceAtLeast(1f))
            for (i in 1 until points.size) {
                lineTo(points[i].first.coerceAtLeast(1f), points[i].second.coerceAtLeast(1f))
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(60L, 4_000L))
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build(), "stroke")
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription, tag: String): Result<String> =
        suspendCancellableCoroutine { cont ->
            val resumed = AtomicBoolean(false)
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (resumed.compareAndSet(false, true)) cont.resume(Result.success("$tag ok"))
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (resumed.compareAndSet(false, true)) {
                            cont.resume(Result.failure(IllegalStateException("تم إلغاء الإيماءة ($tag).")))
                        }
                    }
                },
                null
            )
            if (!accepted && resumed.compareAndSet(false, true)) {
                cont.resume(Result.failure(IllegalStateException("النظام رفض تنفيذ الإيماءة ($tag).")))
            }
        }

    private fun captureCurrentScreen(): ScreenSnapshot {
        val root = rootInActiveWindow ?: return ScreenSnapshot(
            packageName = "",
            blockedReason = "لا توجد نافذة نشطة قابلة للقراءة حالياً."
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(pkg)) {
            return ScreenSnapshot(
                packageName = pkg,
                blockedReason = "تم حظر قراءة شاشة هذا التطبيق لحماية خصوصيتك (تطبيق بنكي/مالي/أمان)."
            )
        }
        val lines = mutableListOf<String>()
        val seen = HashSet<String>()
        traverseText(root, lines, seen, depth = 0, maxItems = 85)
        return ScreenSnapshot(packageName = pkg, lines = lines)
    }

    private fun traverseText(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        seen: MutableSet<String>,
        depth: Int,
        maxItems: Int
    ) {
        if (node == null || out.size >= maxItems || depth > 22) return
        if (node.isPassword) {
            if (seen.add("[حقل كلمة سر مخفي]")) out.add("[حقل كلمة سر مخفي]")
            return
        }
        val rawText = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val value = rawText.ifBlank { desc }
        if (value.isNotEmpty() && !PrivacyGuard.containsSensitiveSecret(value)) {
            val tag = when {
                node.isEditable -> "[حقل] "
                node.isClickable -> "[زر] "
                else -> ""
            }
            val line = "$tag${value.take(180)}"
            if (seen.add(line)) out.add(line)
        }
        for (i in 0 until node.childCount) {
            traverseText(node.getChild(i), out, seen, depth + 1, maxItems)
        }
    }

    private fun requireSafeRoot(): Result<AccessibilityNodeInfo> {
        val root = rootInActiveWindow
            ?: return Result.failure(IllegalStateException("لا توجد شاشة نشطة حالياً."))
        val pkg = root.packageName?.toString().orEmpty()
        if (PrivacyGuard.isBlockedScreenAgentPackage(pkg)) {
            return Result.failure(SecurityException("محظور التفاعل مع هذا التطبيق لحماية خصوصيتك."))
        }
        return Result.success(root)
    }

    private fun performClickByText(targetLabel: String, longClick: Boolean = false): Result<String> {
        val root = requireSafeRoot().getOrElse { return Result.failure(it) }
        val q = targetLabel.trim().lowercase()
        if (q.length < 2) {
            return Result.failure(IllegalArgumentException("اسم العنصر قصير جداً."))
        }
        val found = findActionableNode(root, q, 0, longClick)
            ?: return Result.failure(IllegalStateException("لم أجد عنصراً باسم «$targetLabel» على الشاشة الحالية."))
        val actionId = if (longClick) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        val ok = found.performAction(actionId)
        val verb = if (longClick) "الضغط المطوّل على" else "الضغط على"
        return if (ok) Result.success("تم $verb «$targetLabel» ✓")
        else Result.failure(IllegalStateException("تعذر $verb «$targetLabel»."))
    }

    private fun findActionableNode(
        node: AccessibilityNodeInfo?,
        queryLower: String,
        depth: Int,
        longClick: Boolean
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 24 || node.isPassword) return null
        val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
        val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        if ((t.contains(queryLower) || d.contains(queryLower)) && node.isEnabled) {
            var cursor: AccessibilityNodeInfo? = node
            var hops = 0
            while (cursor != null && hops < 4) {
                val eligible = if (longClick) cursor.isLongClickable else cursor.isClickable
                if (eligible) return cursor
                cursor = cursor.parent
                hops++
            }
        }
        for (i in 0 until node.childCount) {
            val hit = findActionableNode(node.getChild(i), queryLower, depth + 1, longClick)
            if (hit != null) return hit
        }
        return null
    }

    private fun performTypeText(text: String, fieldHint: String?): Result<String> {
        val root = requireSafeRoot().getOrElse { return Result.failure(it) }
        val cleanHint = fieldHint?.trim()?.lowercase().orEmpty()
        val target = if (cleanHint.isNotEmpty()) {
            findEditableByHint(root, cleanHint, 0)
        } else {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && !it.isPassword }
                ?: findFirstEditable(root, 0)
        } ?: return Result.failure(IllegalStateException("لم أجد حقل كتابة غير محمي على الشاشة الحالية."))

        if (target.isPassword) {
            return Result.failure(SecurityException("محظور الكتابة تلقائياً في حقول كلمات السر."))
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) Result.success("تمت كتابة النص في الحقل ✓")
        else Result.failure(IllegalStateException("تعذر إدخال النص في الحقل."))
    }

    private fun findEditableByHint(node: AccessibilityNodeInfo?, hintLower: String, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 24 || node.isPassword) return null
        if (node.isEditable && node.isEnabled) {
            val t = node.text?.toString()?.lowercase().orEmpty()
            val d = node.contentDescription?.toString()?.lowercase().orEmpty()
            val h = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.lowercase().orEmpty() else ""
            if (t.contains(hintLower) || d.contains(hintLower) || h.contains(hintLower)) return node
        }
        for (i in 0 until node.childCount) {
            findEditableByHint(node.getChild(i), hintLower, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 24 || node.isPassword) return null
        if (node.isEditable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            findFirstEditable(node.getChild(i), depth + 1)?.let { return it }
        }
        return null
    }

    private fun performScroll(direction: String): Result<String> {
        val root = requireSafeRoot().getOrElse { return Result.failure(it) }
        val dir = direction.trim().lowercase()
        val isVertical = dir == "down" || dir == "up"
        if (isVertical) {
            val scrollable = findScrollableNode(root, 0)
            if (scrollable != null) {
                val actionId = if (dir == "down") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (scrollable.performAction(actionId)) {
                    return Result.success(if (dir == "down") "تم التمرير لأسفل ✓" else "تم التمرير لأعلى ✓")
                }
            }
        }
        return performSwipeGesture(dir)
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 20) return null
        if (node.isScrollable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            findScrollableNode(node.getChild(i), depth + 1)?.let { return it }
        }
        return null
    }

    private fun performSwipeGesture(direction: String): Result<String> {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(360f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(640f)
        val (sx, sy, ex, ey, labelAr) = when (direction.trim().lowercase()) {
            "down", "اسفل", "تحت" -> SwipeSpec(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f, "لأسفل")
            "up", "اعلى", "فوق" -> SwipeSpec(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.74f, "لأعلى")
            "left", "يسار" -> SwipeSpec(w * 0.80f, h * 0.50f, w * 0.20f, h * 0.50f, "لليسار")
            "right", "يمين" -> SwipeSpec(w * 0.20f, h * 0.50f, w * 0.80f, h * 0.50f, "لليمين")
            else -> return Result.failure(IllegalArgumentException("اتجاه غير معروف: $direction"))
        }
        orbOverlay?.animateSwipe(sx, sy, ex, ey, 260L)
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 260L))
            .build()
        val dispatched = dispatchGesture(gesture, null, null)
        return if (dispatched) Result.success("تم التمرير $labelAr ✓")
        else Result.failure(IllegalStateException("تعذر تنفيذ إيماءة التمرير — تأكد من تفعيل صلاحية التحكم الكامل."))
    }

    private fun doGlobalNavigation(action: String): Result<String> {
        val (globalId, labelAr) = when (action.trim().lowercase()) {
            "back", "رجوع", "عودة" -> GLOBAL_ACTION_BACK to "الرجوع للخلف"
            "home", "رئيسية", "الهوم" -> GLOBAL_ACTION_HOME to "الانتقال للشاشة الرئيسية"
            "recents", "الحديثة", "الأخيرة" -> GLOBAL_ACTION_RECENTS to "فتح التطبيقات الأخيرة"
            "notifications", "notif", "إشعارات" -> GLOBAL_ACTION_NOTIFICATIONS to "فتح ستارة الإشعارات"
            "quick_settings", "qs", "إعدادات سريعة" -> GLOBAL_ACTION_QUICK_SETTINGS to "فتح الإعدادات السريعة"
            "power_dialog", "power", "طاقة" -> GLOBAL_ACTION_POWER_DIALOG to "فتح قائمة الطاقة"
            "lock_screen", "lock", "قفل" -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    return Result.failure(UnsupportedOperationException("قفل الشاشة يتطلب Android 9 أو أحدث."))
                }
                GLOBAL_ACTION_LOCK_SCREEN to "قفل الشاشة"
            }
            "screenshot", "لقطة" -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    return Result.failure(UnsupportedOperationException("أخذ لقطة الشاشة يتطلب Android 9 أو أحدث."))
                }
                GLOBAL_ACTION_TAKE_SCREENSHOT to "التقاط لقطة شاشة"
            }
            else -> return Result.failure(IllegalArgumentException("إجراء تنقّل غير معروف: $action"))
        }
        val ok = performGlobalAction(globalId)
        return if (ok) Result.success("تم $labelAr ✓")
        else Result.failure(IllegalStateException("تعذر تنفيذ «$labelAr»."))
    }

    private data class SwipeSpec(val sx: Float, val sy: Float, val ex: Float, val ey: Float, val labelAr: String)

    companion object {
        private const val MAX_CONTINUOUS_SILENT_TIMEOUTS = 4

        @Volatile
        private var instanceRef: WeakReference<MindAccessibilityService>? = null

        fun isEnabled(context: Context): Boolean {
            if (instanceRef?.get() != null) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.contains("${context.packageName}/${MindAccessibilityService::class.java.name}") ||
                enabled.contains("${context.packageName}/.data.agent.MindAccessibilityService")
        }

        fun getInstance(): MindAccessibilityService? = instanceRef?.get()

        fun refreshOverlayFromSettings() {
            instanceRef?.get()?.applyOrbVisibilityFromSettings()
        }

        fun triggerOrbVoiceCommand(): Boolean {
            val svc = instanceRef?.get() ?: return false
            svc.startOrbVoiceTask()
            return true
        }

        fun triggerTextGoal(goal: String): Boolean {
            val svc = instanceRef?.get() ?: return false
            svc.startTextGoalTask(goal)
            return true
        }

        fun stopActiveOrbTask() {
            instanceRef?.get()?.stopActiveTask(showToast = true)
        }

        fun getCurrentScreenSnapshot(): ScreenSnapshot? = instanceRef?.get()?.captureCurrentScreen()

        fun clickByLabel(label: String): Result<String> {
            val svc = instanceRef?.get()
                ?: return Result.failure(IllegalStateException("خدمة التحكم وقراءة الشاشة غير مفعّلة في إعدادات الهاتف."))
            return svc.performClickByText(label, longClick = false)
        }

        fun longClickByLabel(label: String): Result<String> {
            val svc = instanceRef?.get()
                ?: return Result.failure(IllegalStateException("خدمة التحكم وقراءة الشاشة غير مفعّلة في إعدادات الهاتف."))
            return svc.performClickByText(label, longClick = true)
        }

        fun typeText(text: String, fieldHint: String? = null): Result<String> {
            val svc = instanceRef?.get()
                ?: return Result.failure(IllegalStateException("خدمة التحكم وقراءة الشاشة غير مفعّلة في إعدادات الهاتف."))
            return svc.performTypeText(text, fieldHint)
        }

        fun scrollScreen(direction: String): Result<String> {
            val svc = instanceRef?.get()
                ?: return Result.failure(IllegalStateException("خدمة التحكم وقراءة الشاشة غير مفعّلة في إعدادات الهاتف."))
            return svc.performScroll(direction)
        }

        fun performGlobalNavigation(action: String): Result<String> {
            val svc = instanceRef?.get()
                ?: return Result.failure(IllegalStateException("فعّل «تحكم وقارئ شاشة يزن» من إعدادات تسهيلات الاستخدام أولاً."))
            return svc.doGlobalNavigation(action)
        }
    }
}
