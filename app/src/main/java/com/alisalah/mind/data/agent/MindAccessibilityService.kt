package com.alisalah.mind.data.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.alisalah.mind.data.niko.PrivacyGuard
import java.lang.ref.WeakReference

data class ScreenSnapshot(
    val packageName: String,
    val blockedReason: String? = null,
    val lines: List<String> = emptyList()
)

class MindAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Lightweight: only snapshot on demand when the user asks Yazan to read or control the screen
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    private fun captureCurrentScreen(): ScreenSnapshot {
        val root = rootInActiveWindow ?: return ScreenSnapshot(
            packageName = "",
            blockedReason = "لا توجد نافذة نشطة قابلة للقراءة حالياً."
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && PrivacyGuard.isBlockedPackage(pkg)) {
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
        if (pkg.isNotBlank() && PrivacyGuard.isBlockedPackage(pkg)) {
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
        // Gesture fallback (supports vertical & horizontal swipe)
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
