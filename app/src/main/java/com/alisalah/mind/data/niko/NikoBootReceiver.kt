package com.alisalah.mind.data.niko

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.alisalah.mind.MainActivity
import com.alisalah.mind.data.local.AppSettingsStore

class NikoBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED
            )
        ) return

        // Always keep Daily Brief alarm in sync after reboot, update, or clock/timezone change
        com.alisalah.mind.data.agent.DailyBriefScheduler.scheduleIfEnabled(context)

        if (action != Intent.ACTION_BOOT_COMPLETED) return
        val settings = AppSettingsStore(context).load()
        if (!settings.alwaysOnVoiceEnabled || !settings.voiceStartOnBoot) return

        // On Android 15+, background microphone FGS start from boot may be blocked by OS policy;
        // fallback cleanly to a one-tap resume notification.
        runCatching {
            NikoVoiceService.start(context)
        }.onFailure {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel("niko_boot", "تشغيل يزن", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val open = PendingIntent.getActivity(
                context,
                99,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(context, "niko_boot")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("تشغيل يزن الصوتي")
                .setContentText("اضغط لتفعيل وضع الاستماع 24 ساعة بعد إعادة التشغيل")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(4099, n)
        }
    }
}
