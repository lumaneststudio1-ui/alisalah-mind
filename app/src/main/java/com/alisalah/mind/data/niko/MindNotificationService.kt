package com.alisalah.mind.data.niko

import android.app.Notification
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.alisalah.mind.MindApp
import com.alisalah.mind.data.local.CapturedEventEntity
import com.alisalah.mind.data.local.PersonProfileEntity
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MindNotificationService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (PrivacyGuard.isBlockedPackage(pkg)) return

        val app = application as? MindApp ?: return
        val settings = app.settingsStore.load()
        if (!settings.notifCaptureEnabled) return
        if (pkg !in settings.allowedNotifPackages) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = bigText.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        }
        if (text.isBlank()) return
        if (PrivacyGuard.containsSensitiveSecret("$title $text")) return

        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

        val sender = title.ifBlank { appLabel }.take(80)
        val cleanText = text.take(450)
        val ts = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

        scope.launch {
            runCatching {
                val dao = app.database.mindDao()
                val recent = dao.getRecentEvents(10)
                val isDuplicate = recent.any {
                    it.packageName == pkg && it.senderName == sender && it.messageText == cleanText &&
                        kotlin.math.abs(it.timestamp - ts) < 15_000L
                }
                if (isDuplicate) return@launch

                dao.insertCapturedEvent(
                    CapturedEventEntity(
                        packageName = pkg,
                        appLabel = appLabel,
                        senderName = sender,
                        messageText = cleanText,
                        timestamp = ts
                    )
                )
                // Keep storage crisp & light (last 300 notifications)
                dao.trimCapturedEvents(keepLimit = 300)

                // Auto-update or create PersonProfile for this sender
                val normSender = ArabicTextNormalizer.normalize(sender)
                val people = dao.getAllPeople()
                val existing = people.firstOrNull { ArabicTextNormalizer.normalize(it.name) == normSender }
                val channel = when {
                    pkg.contains("whatsapp") -> "whatsapp"
                    pkg.contains("telegram") -> "telegram"
                    pkg.contains("gm") -> "email"
                    else -> "sms"
                }
                if (existing != null) {
                    dao.updatePerson(
                        existing.copy(
                            interactionCount = existing.interactionCount + 1,
                            lastMessagePreview = cleanText.take(140),
                            lastContactedAt = ts,
                            channel = if (existing.channel.isBlank()) channel else existing.channel
                        )
                    )
                } else if (sender.length >= 2 && sender != appLabel) {
                    dao.insertPerson(
                        PersonProfileEntity(
                            name = sender,
                            channel = channel,
                            interactionCount = 1,
                            lastMessagePreview = cleanText.take(140),
                            lastContactedAt = ts,
                            autoCreated = true
                        )
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        fun isPermissionGranted(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                .orEmpty()
            return flat.contains(context.packageName)
        }
    }
}
