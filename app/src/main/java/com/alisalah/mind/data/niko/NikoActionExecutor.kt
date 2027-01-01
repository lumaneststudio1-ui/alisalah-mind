package com.alisalah.mind.data.niko

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import java.net.URLEncoder

object NikoActionExecutor {

    fun execute(context: Context, action: NikoAction): Result<String> = runCatching {
        when (action.type) {
            NikoActionType.WHATSAPP -> {
                val digits = action.phone.filter { it.isDigit() }
                val encoded = URLEncoder.encode(action.text, "UTF-8")
                if (digits.length >= 7) {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encoded")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } else {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, action.text)
                        setPackage("com.whatsapp")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        val fallback = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, action.text)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(Intent.createChooser(fallback, "إرسال عبر...").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                "تم فتح واتساب بالمسودة الجاهزة ✓"
            }

            NikoActionType.SMS -> {
                val digits = action.phone.filter { it.isDigit() || it == '+' }
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
                    putExtra("sms_body", action.text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "تم فتح تطبيق الرسائل بالمسودة الجاهزة ✓"
            }

            NikoActionType.CALL -> {
                val digits = action.phone.filter { it.isDigit() || it == '+' }
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "تم فتح شاشة الاتصال بالرقم ✓"
            }

            NikoActionType.ALARM -> {
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    action.hour?.let { putExtra(AlarmClock.EXTRA_HOUR, it) }
                    action.minute?.let { putExtra(AlarmClock.EXTRA_MINUTES, it) }
                    if (action.title.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, action.title)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "تم فتح المنبّه لضبطه ✓"
            }

            NikoActionType.CALENDAR -> {
                val start = action.dateEpochMs ?: (System.currentTimeMillis() + 3_600_000L)
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(CalendarContract.Events.TITLE, action.title.ifBlank { action.text.take(40) })
                    putExtra(CalendarContract.Events.DESCRIPTION, action.text)
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                    putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000L)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "تم فتح التقويم لإضافة الموعد ✓"
            }

            NikoActionType.SAVE_MEMORY -> "تم الحفظ في ذاكرة عقلي ✓"
        }
    }
}
