package com.alisalah.mind.data.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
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
        // Lightweight: only snapshot on demand when the user asks Yazan to read the screen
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
            val tag = if (node.isClickable) "[زر] " else ""
            val line = "$tag${value.take(180)}"
            if (seen.add(line)) out.add(line)
        }
        for (i in 0 until node.childCount) {
            traverseText(node.getChild(i), out, seen, depth + 1, maxItems)
        }
    }

    private fun performClickByText(targetLabel: String): Result<String> {
        val root = rootInActiveWindow
            ?: return Result.failure(IllegalStateException("لا توجد شاشة نشطة حالياً."))
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && PrivacyGuard.isBlockedPackage(pkg)) {
            return Result.failure(SecurityException("محظور التفاعل مع هذا التطبيق لحماية خصوصيتك."))
        }
        val q = targetLabel.trim().lowercase()
        if (q.length < 2) {
            return Result.failure(IllegalArgumentException("اسم العنصر قصير جداً."))
        }
        val found = findClickableNode(root, q, 0)
            ?: return Result.failure(IllegalStateException("لم أجد عنصراً باسم «$targetLabel» على الشاشة الحالية."))
        val ok = found.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return if (ok) Result.success("تم الضغط على «$targetLabel» ✓")
        else Result.failure(IllegalStateException("تعذر الضغط على «$targetLabel»."))
    }

    private fun findClickableNode(node: AccessibilityNodeInfo?, queryLower: String, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 24 || node.isPassword) return null
        val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
        val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        if ((t.contains(queryLower) || d.contains(queryLower)) && node.isEnabled) {
            var cursor: AccessibilityNodeInfo? = node
            var hops = 0
            while (cursor != null && hops < 4) {
                if (cursor.isClickable) return cursor
                cursor = cursor.parent
                hops++
            }
        }
        for (i in 0 until node.childCount) {
            val hit = findClickableNode(node.getChild(i), queryLower, depth + 1)
            if (hit != null) return hit
        }
        return null
    }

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
                ?: return Result.failure(IllegalStateException("خدمة قراءة الشاشة غير مفعّلة في إعدادات الهاتف."))
            return svc.performClickByText(label)
        }
    }
}
