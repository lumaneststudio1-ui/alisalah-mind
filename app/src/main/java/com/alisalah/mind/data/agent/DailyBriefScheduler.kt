package com.alisalah.mind.data.agent

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.alisalah.mind.MainActivity
import com.alisalah.mind.MindApp
import com.alisalah.mind.data.local.AppSettingsStore
import com.alisalah.mind.data.niko.DeviceContextImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

object DailyBriefScheduler {
    private const val REQ_CODE = 5101

    fun scheduleOrCancel(context: Context, enabled: Boolean, hour: Int = 8, minute: Int = 0) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, DailyBriefReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.cancel(pi)
        if (!enabled) return

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            cal.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            pi
        )
    }

    fun scheduleIfEnabled(context: Context) {
        val s = AppSettingsStore(context).load()
        scheduleOrCancel(context, s.dailyBriefEnabled, s.dailyBriefHour, s.dailyBriefMinute)
    }
}

class DailyBriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val settings = AppSettingsStore(context).load()
        if (!settings.dailyBriefEnabled) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MindApp
                val dao = app.database.mindDao()
                val events = dao.getRecentEvents(8)
                val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val pct = bm?.let {
                    val lvl = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scl = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (lvl >= 0 && scl > 0) (lvl * 100) / scl else -1
                } ?: -1
                val calSummary = DeviceContextImporter.readUpcomingCalendarSummary(context).getOrNull()?.second.orEmpty()

                val brief = buildString {
                    val name = settings.userName.ifBlank { "صديقي" }
                    append("صباح الخير يا $name ☀️\n")
                    if (pct >= 0) append("البطارية الآن: $pct%\n")
                    if (calSummary.isNotBlank()) {
                        append("مواعيدك:\n").append(calSummary.take(260)).append("\n")
                    }
                    if (events.isNotEmpty()) {
                        append("آخر الإشعارات (${events.size}): ")
                        append(events.take(3).joinToString(" • ") { "${it.senderName}: ${it.messageText.take(40)}" })
                    } else {
                        append("لا توجد إشعارات معلّقة جديدة.")
                    }
                }.trim()

                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    nm.createNotificationChannel(
                        NotificationChannel("yazan_daily_brief", "الملخص الصباحي من يزن", NotificationManager.IMPORTANCE_DEFAULT)
                    )
                }
                val open = PendingIntent.getActivity(
                    context,
                    5102,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val n = NotificationCompat.Builder(context, "yazan_daily_brief")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("ملخصك الصباحي من ${settings.assistantName}")
                    .setContentText(brief.lineSequence().take(2).joinToString(" • "))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(brief))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                nm.notify(5102, n)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
