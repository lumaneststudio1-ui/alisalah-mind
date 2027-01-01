package com.alisalah.mind.data.niko

import android.content.Context
import android.provider.CallLog
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Telephony
import com.alisalah.mind.data.local.MindDao
import com.alisalah.mind.data.local.PersonProfileEntity
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ContextSyncResult(
    val contactsMerged: Int = 0,
    val callsAnalyzed: Int = 0,
    val smsImported: Int = 0,
    val calendarEventsImported: Int = 0,
    val summaryText: String = ""
)

object DeviceContextImporter {

    suspend fun importContacts(context: Context, dao: MindDao): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val existingByPhone = dao.getAllPeople()
                .filter { it.phone.isNotBlank() }
                .associateBy { normalizePhone(it.phone) }
                .toMutableMap()
            val existingByName = dao.getAllPeople()
                .associateBy { ArabicTextNormalizer.normalize(it.name) }
                .toMutableMap()

            var merged = 0
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { c ->
                val nameIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && merged < 400) {
                    val name = c.getString(nameIdx)?.trim().orEmpty()
                    val num = c.getString(numIdx)?.trim().orEmpty()
                    if (name.isEmpty() || num.isEmpty()) continue
                    val normPhone = normalizePhone(num)
                    val normName = ArabicTextNormalizer.normalize(name)
                    val existing = existingByPhone[normPhone] ?: existingByName[normName]
                    if (existing != null) {
                        if (existing.phone.isBlank()) {
                            dao.updatePerson(existing.copy(phone = num))
                        }
                    } else {
                        val id = dao.insertPerson(
                            PersonProfileEntity(
                                name = name,
                                phone = num,
                                channel = "call",
                                autoCreated = true
                            )
                        )
                        val inserted = PersonProfileEntity(id = id, name = name, phone = num)
                        existingByPhone[normPhone] = inserted
                        existingByName[normName] = inserted
                        merged++
                    }
                }
            }
            merged
        }
    }

    suspend fun importCallLogStats(context: Context, dao: MindDao): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val counts = HashMap<String, Pair<String, Int>>() // normPhone -> (displayName, count)
            val lastSeen = HashMap<String, Long>()
            var total = 0

            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.DATE
                ),
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                val nameIdx = c.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                val numIdx = c.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val dateIdx = c.getColumnIndexOrThrow(CallLog.Calls.DATE)
                while (c.moveToNext() && total < 250) {
                    val rawNum = c.getString(numIdx)?.trim().orEmpty()
                    if (rawNum.isEmpty()) continue
                    val name = c.getString(nameIdx)?.trim().orEmpty().ifBlank { rawNum }
                    val date = c.getLong(dateIdx)
                    val key = normalizePhone(rawNum)
                    val prev = counts[key]
                    counts[key] = (if (prev != null && prev.first != rawNum) prev.first else name) to ((prev?.second ?: 0) + 1)
                    if ((lastSeen[key] ?: 0L) < date) lastSeen[key] = date
                    total++
                }
            }

            val existing = dao.getAllPeople().associateBy { normalizePhone(it.phone) }
            for ((normPhone, pair) in counts.entries.sortedByDescending { it.value.second }.take(60)) {
                val found = existing[normPhone]
                if (found != null) {
                    dao.updatePerson(
                        found.copy(
                            interactionCount = maxOf(found.interactionCount, pair.second),
                            lastContactedAt = maxOf(found.lastContactedAt, lastSeen[normPhone] ?: 0L)
                        )
                    )
                } else {
                    dao.insertPerson(
                        PersonProfileEntity(
                            name = pair.first,
                            phone = normPhone,
                            channel = "call",
                            interactionCount = pair.second,
                            lastContactedAt = lastSeen[normPhone] ?: 0L,
                            autoCreated = true
                        )
                    )
                }
            }
            total
        }
    }

    suspend fun readSafeSmsSummary(
        context: Context,
        maxMessages: Int = 80,
        allowRootFallback: Boolean = false
    ): Result<Pair<Int, String>> = withContext(Dispatchers.IO) {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        // 1) Try standard ContentResolver first
        val standardAttempt = runCatching {
            val lines = mutableListOf<String>()
            var skippedSensitive = 0
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE
                ),
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                val addrIdx = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyIdx = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateIdx = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
                val typeIdx = c.getColumnIndexOrThrow(Telephony.Sms.TYPE)
                var read = 0
                while (c.moveToNext() && read < maxMessages) {
                    read++
                    val addr = c.getString(addrIdx).orEmpty()
                    val body = c.getString(bodyIdx).orEmpty().replace('\n', ' ').trim()
                    if (body.isEmpty()) continue
                    if (PrivacyGuard.containsSensitiveSecret(body)) {
                        skippedSensitive++
                        continue
                    }
                    val date = c.getLong(dateIdx)
                    val dir = if (c.getInt(typeIdx) == Telephony.Sms.MESSAGE_TYPE_SENT) "أنا" else addr
                    lines.add("[${fmt.format(Date(date))}] $dir: ${body.take(200)}")
                }
            }
            lines.size to buildSmsSummaryText(lines, skippedSensitive)
        }

        if (standardAttempt.isSuccess) return@withContext standardAttempt

        // 2) Android 16 / Lunaris AOSP sms_restricted view bug workaround via safe root read (if enabled)
        if (allowRootFallback) {
            val rootRaw = RootBridge.querySmsViaRoot(maxMessages)
            if (!rootRaw.isNullOrBlank()) {
                val (count, summary) = parseContentQuerySmsOutput(rootRaw, maxMessages)
                return@withContext Result.success(count to summary)
            }
        }

        val err = standardAttempt.exceptionOrNull()?.message.orEmpty()
        val friendly = if (err.contains("contains_otp", true) || err.contains("sms_restricted", true) || err.contains("SQLITE_ERROR", true)) {
            "نظام Android 16 يقيّد قراءة SMS المباشرة (خطأ sms_restricted). فعّل خيار «الروت الاختياري» بالأسفل ثم أعد الضغط على مزامنة SMS."
        } else {
            "تعذر قراءة الرسائل: ${err.take(120)}"
        }
        Result.failure(IllegalStateException(friendly))
    }

    fun parseContentQuerySmsOutput(rawOutput: String, maxMessages: Int = 80): Pair<Int, String> {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val chunks = rawOutput.split(Regex("(?m)^Row:\\s*\\d+\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(maxMessages)

        val lines = mutableListOf<String>()
        var skippedSensitive = 0
        val rowRegex = Regex(
            "^address=(.*?),\\s*body=(.*),\\s*date=(\\d+),\\s*type=(\\d+)\\s*$",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        for (chunk in chunks) {
            val m = rowRegex.find(chunk) ?: continue
            val addr = m.groupValues[1].trim()
            val body = m.groupValues[2].replace('\n', ' ').trim()
            if (body.isEmpty()) continue
            if (PrivacyGuard.containsSensitiveSecret(body)) {
                skippedSensitive++
                continue
            }
            val dateMs = m.groupValues[3].toLongOrNull() ?: 0L
            val type = m.groupValues[4].toIntOrNull() ?: 1
            val dir = if (type == 2) "أنا" else addr
            val dateLabel = if (dateMs > 0L) fmt.format(Date(dateMs)) else ""
            lines.add("[$dateLabel] $dir: ${body.take(200)}")
        }
        return lines.size to buildSmsSummaryText(lines, skippedSensitive)
    }

    private fun buildSmsSummaryText(lines: List<String>, skippedSensitive: Int): String = buildString {
        append("ملخص أحدث الرسائل النصية (تم حجب $skippedSensitive رسالة حساسة/OTP تلقائياً):\n\n")
        append(lines.joinToString("\n"))
    }

    suspend fun readUpcomingCalendarSummary(context: Context, daysAhead: Int = 30): Result<Pair<Int, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val end = now + daysAhead * 86_400_000L
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                val lines = mutableListOf<String>()
                context.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    arrayOf(
                        CalendarContract.Events.TITLE,
                        CalendarContract.Events.DTSTART,
                        CalendarContract.Events.DESCRIPTION
                    ),
                    "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?",
                    arrayOf(now.toString(), end.toString()),
                    "${CalendarContract.Events.DTSTART} ASC"
                )?.use { c ->
                    val titleIdx = c.getColumnIndexOrThrow(CalendarContract.Events.TITLE)
                    val startIdx = c.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)
                    val descIdx = c.getColumnIndexOrThrow(CalendarContract.Events.DESCRIPTION)
                    while (c.moveToNext() && lines.size < 60) {
                        val title = c.getString(titleIdx).orEmpty().trim()
                        if (title.isEmpty()) continue
                        val start = c.getLong(startIdx)
                        val desc = c.getString(descIdx).orEmpty().replace('\n', ' ').trim().take(120)
                        lines.add("• [${fmt.format(Date(start))}] $title" + if (desc.isNotBlank()) " — $desc" else "")
                    }
                }
                val text = if (lines.isEmpty()) "لا توجد مواعيد مسجلة في التقويم خلال الـ $daysAhead يوماً القادمة."
                else "المواعيد القادمة خلال $daysAhead يوماً:\n\n" + lines.joinToString("\n")
                lines.size to text
            }
        }

    fun normalizePhone(phone: String): String {
        val digits = phone.filter { it.isDigit() }
        return if (digits.length > 9) digits.takeLast(9) else digits
    }
}
