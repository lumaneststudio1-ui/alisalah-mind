package com.alisalah.mind.data.agent

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.alisalah.mind.data.rag.ArabicTextNormalizer

sealed class DirectDeviceAction {
    data class Navigate(val action: String) : DirectDeviceAction()
    data class Scroll(val direction: String) : DirectDeviceAction()
    data class Flashlight(val enabled: Boolean) : DirectDeviceAction()
    data class SoundMode(val mode: String) : DirectDeviceAction()
    data class VolumeAdjust(val stream: String, val delta: Int? = null, val percent: Int? = null) : DirectDeviceAction()
    data class OpenSettings(val section: String) : DirectDeviceAction()
    data class IncomingCall(val action: String) : DirectDeviceAction()
}

object DeviceControlHelper {

    fun hasDndAccess(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    fun hasWriteSettings(context: Context): Boolean = Settings.System.canWrite(context)

    fun hasAnswerCallsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED

    fun setVolume(
        context: Context,
        stream: String = "media",
        percent: Int? = null,
        delta: Int? = null
    ): Result<String> = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: error("تعذر الوصول لإدارة الصوت.")
        val (streamType, labelAr) = when (stream.trim().lowercase()) {
            "ring", "ringer", "رنين", "المكالمات" -> AudioManager.STREAM_RING to "الرنين"
            "alarm", "منبه", "المنبه" -> AudioManager.STREAM_ALARM to "المنبّه"
            "notification", "notif", "اشعارات", "الإشعارات" -> AudioManager.STREAM_NOTIFICATION to "الإشعارات"
            "call", "voice", "مكالمة" -> AudioManager.STREAM_VOICE_CALL to "صوت المكالمة"
            else -> AudioManager.STREAM_MUSIC to "الوسائط"
        }
        val max = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val current = am.getStreamVolume(streamType)
        val target = when {
            percent != null -> ((percent.coerceIn(0, 100) * max) / 100f).toInt().coerceIn(0, max)
            delta != null -> (current + delta).coerceIn(0, max)
            else -> current
        }
        am.setStreamVolume(streamType, target, AudioManager.FLAG_SHOW_UI)
        val pct = (target * 100) / max
        "تم ضبط صوت $labelAr إلى $pct% ($target/$max) ✓"
    }

    fun setSoundMode(context: Context, mode: String): Result<String> = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: error("تعذر الوصول لإدارة الصوت.")
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: error("تعذر الوصول لإدارة الإشعارات.")
        when (mode.trim().lowercase()) {
            "normal", "عادي", "صوت" -> {
                if (nm.isNotificationPolicyAccessGranted) {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                }
                am.ringerMode = AudioManager.RINGER_MODE_NORMAL
                "تم تفعيل الوضع العادي (صوت) ✓"
            }
            "vibrate", "اهتزاز" -> {
                am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                "تم تفعيل وضع الاهتزاز ✓"
            }
            "silent", "mute", "صامت", "كتم" -> {
                if (!nm.isNotificationPolicyAccessGranted) {
                    openSystemSettings(context, "dnd")
                    return@runCatching "يلزم تفعيل إذن «عدم الإزعاج» أولاً لوضع الهاتف على الصامت — فتحت لك صفحة الإذن."
                }
                am.ringerMode = AudioManager.RINGER_MODE_SILENT
                "تم تفعيل الوضع الصامت ✓"
            }
            "dnd_on", "dnd", "عدم الإزعاج" -> {
                if (!nm.isNotificationPolicyAccessGranted) {
                    openSystemSettings(context, "dnd")
                    return@runCatching "يلزم تفعيل إذن «عدم الإزعاج» أولاً — فتحت لك صفحة الإذن."
                }
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                "تم تفعيل وضع عدم الإزعاج ✓"
            }
            "dnd_off", "إلغاء عدم الإزعاج" -> {
                if (!nm.isNotificationPolicyAccessGranted) {
                    openSystemSettings(context, "dnd")
                    return@runCatching "يلزم تفعيل إذن «عدم الإزعاج» أولاً — فتحت لك صفحة الإذن."
                }
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                "تم إيقاف وضع عدم الإزعاج ✓"
            }
            else -> error("وضع غير معروف: $mode")
        }
    }

    fun setBrightness(
        context: Context,
        percent: Int? = null,
        auto: Boolean? = null
    ): Result<String> = runCatching {
        if (!Settings.System.canWrite(context)) {
            openSystemSettings(context, "write_settings")
            return@runCatching "يلزم تفعيل إذن «تعديل إعدادات النظام» للتحكم في السطوع — فتحت لك صفحة الإذن."
        }
        val cr = context.contentResolver
        if (auto == true) {
            Settings.System.putInt(
                cr,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            )
            return@runCatching "تم تفعيل السطوع التلقائي ✓"
        }
        Settings.System.putInt(
            cr,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        if (percent != null) {
            val clamped = percent.coerceIn(1, 100)
            val raw = ((clamped * 255) / 100f).toInt().coerceIn(5, 255)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, raw)
            return@runCatching "تم ضبط سطوع الشاشة إلى $clamped% ✓"
        }
        "تم تحويل السطوع إلى الوضع اليدوي ✓"
    }

    fun setFlashlight(context: Context, enabled: Boolean): Result<String> = runCatching {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: error("تعذر الوصول لوحدة الكاميرا/الكشاف.")
        val torchCamId = cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("الجهاز لا يدعم الكشاف.")
        cm.setTorchMode(torchCamId, enabled)
        if (enabled) "تم تشغيل الكشاف ✓" else "تم إطفاء الكشاف ✓"
    }

    @SuppressLint("MissingPermission")
    fun handleIncomingCall(context: Context, action: String): Result<String> = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            error("هذه الميزة تتطلب Android 8 أو أحدث.")
        }
        if (!hasAnswerCallsPermission(context)) {
            error("يلزم منح إذن الرد على المكالمات من شاشة «يزن والهاتف» أولاً.")
        }
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            ?: error("تعذر الوصول لخدمة المكالمات.")
        when (action.trim().lowercase()) {
            "answer", "accept", "رد" -> {
                @Suppress("DEPRECATION")
                tm.acceptRingingCall()
                "تم الرد على المكالمة ✓"
            }
            "end", "reject", "hangup", "انهاء", "رفض" -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    error("إنهاء المكالمة تلقائياً يتطلب Android 9 أو أحدث.")
                }
                @Suppress("DEPRECATION")
                val ok = tm.endCall()
                if (ok) "تم إنهاء المكالمة ✓" else "لا توجد مكالمة نشطة لإنهائها."
            }
            else -> error("إجراء مكالمة غير معروف: $action")
        }
    }

    fun openSystemSettings(context: Context, section: String): Result<String> = runCatching {
        val key = section.trim().lowercase()
        val (intent, labelAr) = when (key) {
            "wifi", "واي فاي" -> Intent(Settings.ACTION_WIFI_SETTINGS) to "الواي فاي"
            "bluetooth", "bt", "بلوتوث" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS) to "البلوتوث"
            "display", "screen", "الشاشة" -> Intent(Settings.ACTION_DISPLAY_SETTINGS) to "الشاشة"
            "sound", "audio", "الصوت" -> Intent(Settings.ACTION_SOUND_SETTINGS) to "الصوت"
            "battery", "البطارية" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS) to "البطارية"
            "apps", "التطبيقات" -> Intent(Settings.ACTION_APPLICATION_SETTINGS) to "التطبيقات"
            "location", "gps", "الموقع" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) to "الموقع"
            "accessibility", "a11y", "تسهيلات" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) to "تسهيلات الاستخدام"
            "dnd", "عدم الإزعاج" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) to "صلاحية عدم الإزعاج"
            "write_settings", "brightness" -> Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ) to "تعديل إعدادات النظام"
            "assistant", "voice_input" -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS) to "المساعد الافتراضي"
            "notifications", "notif", "الإشعارات" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } to "الإشعارات"
            else -> Intent(Settings.ACTION_SETTINGS) to "الإعدادات"
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        }
        "تم فتح إعدادات $labelAr ✓"
    }

    fun openUrl(context: Context, url: String): Result<String> = runCatching {
        val trimmed = url.trim()
        val uri = Uri.parse(trimmed)
        val scheme = uri.scheme?.lowercase().orEmpty()
        require(scheme == "https" || scheme == "http") { "يُسمح فقط بروابط http/https الآمنة." }
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "تم فتح الرابط ✓"
    }

    fun shareText(context: Context, text: String): Result<String> = runCatching {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "النص فارغ." }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, trimmed)
        }
        val chooser = Intent.createChooser(send, "مشاركة عبر...").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        "تم فتح قائمة المشاركة ✓"
    }

    fun executeDirectAction(context: Context, action: DirectDeviceAction): Result<String> {
        return when (action) {
            is DirectDeviceAction.Navigate -> MindAccessibilityService.performGlobalNavigation(action.action)
            is DirectDeviceAction.Scroll -> MindAccessibilityService.scrollScreen(action.direction)
            is DirectDeviceAction.Flashlight -> setFlashlight(context, action.enabled)
            is DirectDeviceAction.SoundMode -> setSoundMode(context, action.mode)
            is DirectDeviceAction.VolumeAdjust -> setVolume(context, action.stream, action.percent, action.delta)
            is DirectDeviceAction.OpenSettings -> openSystemSettings(context, action.section)
            is DirectDeviceAction.IncomingCall -> handleIncomingCall(context, action.action)
        }
    }

    private val PERCENT_REGEX = Regex("(\\d{1,3})\\s*%?")

    /**
     * Parses short, unambiguous Arabic/English device control and navigation commands
     * so they execute instantaneously without waiting for a cloud LLM round-trip.
     */
    fun extractDirectDeviceAction(userMessage: String): DirectDeviceAction? {
        val trimmed = userMessage.trim()
        if (trimmed.isEmpty() || trimmed.length > 52 || trimmed.contains('؟') || trimmed.contains('?')) {
            return null
        }
        val norm = ArabicTextNormalizer.normalize(trimmed)
            .replace(Regex("^(?:من فضلك |يا يزن |يا عقلي |لو سمحت )+"), "")
            .trim()

        // Global navigation
        when (norm) {
            "ارجع", "ارجع للخلف", "عوده", "رجوع", "back" -> return DirectDeviceAction.Navigate("back")
            "الرييسيه", "الشاشه الرييسيه", "الرئيسيه", "الشاشه الرئيسيه", "الهوم", "home" -> return DirectDeviceAction.Navigate("home")
            "التطبيقات الاخيره", "الحديثه", "المفتوحه", "recents" -> return DirectDeviceAction.Navigate("recents")
            "افتح الاشعارات", "ستاره الاشعارات", "الاشعارات", "notifications" -> return DirectDeviceAction.Navigate("notifications")
            "الاعدادات السريعه", "الستاره السريعه", "quick settings" -> return DirectDeviceAction.Navigate("quick_settings")
            "اقفل الشاشه", "قفل الشاشه", "lock screen" -> return DirectDeviceAction.Navigate("lock_screen")
            "لقطه شاشه", "خذ لقطه شاشه", "سكرين شوت", "screenshot" -> return DirectDeviceAction.Navigate("screenshot")
            "قايمه الطاقه", "قائمه الطاقه", "power menu" -> return DirectDeviceAction.Navigate("power_dialog")
        }

        // Scroll
        when (norm) {
            "انزل", "انزل لتحت", "مرر لاسفل", "نزل الشاشه", "scroll down" -> return DirectDeviceAction.Scroll("down")
            "اطلع", "اطلع لفوق", "مرر لاعلي", "ارفع الشاشه", "scroll up" -> return DirectDeviceAction.Scroll("up")
            "مرر لليسار", "اسحب يسار", "scroll left" -> return DirectDeviceAction.Scroll("left")
            "مرر لليمين", "اسحب يمين", "scroll right" -> return DirectDeviceAction.Scroll("right")
        }

        // Flashlight
        when (norm) {
            "شغل الكشاف", "افتح الكشاف", "شغل الفلاش", "افتح الفلاش", "flashlight on" ->
                return DirectDeviceAction.Flashlight(true)
            "طفي الكشاف", "اطفي الكشاف", "اقفل الكشاف", "سكر الكشاف", "طفي الفلاش", "اقفل الفلاش", "flashlight off" ->
                return DirectDeviceAction.Flashlight(false)
        }

        // Sound & DND
        when (norm) {
            "وضع الصامت", "صامت", "اكتم الصوت", "كتم الصوت", "silent" -> return DirectDeviceAction.SoundMode("silent")
            "وضع الاهتزاز", "اهتزاز", "هزاز", "vibrate" -> return DirectDeviceAction.SoundMode("vibrate")
            "الوضع العادي", "وضع عادي", "رجع الصوت", "normal mode" -> return DirectDeviceAction.SoundMode("normal")
            "فعل عدم الازعاج", "شغل عدم الازعاج", "عدم الازعاج", "dnd on" -> return DirectDeviceAction.SoundMode("dnd_on")
            "اقفل عدم الازعاج", "طفي عدم الازعاج", "الغ عدم الازعاج", "الغي عدم الازعاج", "dnd off" ->
                return DirectDeviceAction.SoundMode("dnd_off")
        }

        // Calls
        when (norm) {
            "رد علي المكالمه", "رد علي الاتصال", "اقبل المكالمه", "answer call" ->
                return DirectDeviceAction.IncomingCall("answer")
            "اقفل المكالمه", "انهاء المكالمه", "ارفض المكالمه", "انهي المكالمه", "end call" ->
                return DirectDeviceAction.IncomingCall("end")
        }

        // Volume quick commands
        if (norm.startsWith("ارفع الصوت") || norm.startsWith("علي الصوت")) {
            val pct = PERCENT_REGEX.find(norm)?.groupValues?.get(1)?.toIntOrNull()
            return DirectDeviceAction.VolumeAdjust("media", delta = if (pct == null) 2 else null, percent = pct)
        }
        if (norm.startsWith("اخفض الصوت") || norm.startsWith("وطي الصوت") || norm.startsWith("نقص الصوت")) {
            val pct = PERCENT_REGEX.find(norm)?.groupValues?.get(1)?.toIntOrNull()
            return DirectDeviceAction.VolumeAdjust("media", delta = if (pct == null) -2 else null, percent = pct)
        }
        if (norm.startsWith("الصوت ") || norm.startsWith("اضبط الصوت")) {
            val pct = PERCENT_REGEX.find(norm)?.groupValues?.get(1)?.toIntOrNull()
            if (pct != null && pct in 0..100) {
                return DirectDeviceAction.VolumeAdjust("media", percent = pct)
            }
        }

        // System settings shortcuts
        if (norm.startsWith("افتح اعدادات ") || norm.startsWith("اعدادات ")) {
            val section = norm.removePrefix("افتح اعدادات ").removePrefix("اعدادات ").trim()
            val mapped = when (section) {
                "الواي فاي", "واي فاي", "الشبكه", "wifi" -> "wifi"
                "البلوتوث", "بلوتوث", "bluetooth" -> "bluetooth"
                "الشاشه", "العرض", "display" -> "display"
                "الصوت", "sound" -> "sound"
                "البطاريه", "بطاريه", "battery" -> "battery"
                "التطبيقات", "apps" -> "apps"
                "الموقع", "gps", "location" -> "location"
                "تسهيلات الاستخدام", "امكانيه الوصول", "accessibility" -> "accessibility"
                "عدم الازعاج", "dnd" -> "dnd"
                else -> null
            }
            if (mapped != null) return DirectDeviceAction.OpenSettings(mapped)
        }

        return null
    }
}
