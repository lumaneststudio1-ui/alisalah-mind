package com.alisalah.mind.data.niko

import org.json.JSONObject

enum class NikoActionType(val labelAr: String) {
    WHATSAPP("إرسال واتساب"),
    SMS("إرسال رسالة SMS"),
    CALL("إجراء اتصال"),
    ALARM("ضبط منبّه"),
    CALENDAR("إضافة موعد"),
    SAVE_MEMORY("حفظ في الذاكرة")
}

data class NikoAction(
    val type: NikoActionType,
    val recipient: String = "",
    val phone: String = "",
    val text: String = "",
    val title: String = "",
    val hour: Int? = null,
    val minute: Int? = null,
    val dateEpochMs: Long? = null
)

data class ParsedNikoReply(
    val visibleText: String,
    val actions: List<NikoAction>
)

object NikoActionParser {
    private val ACTION_BLOCK_REGEX = Regex(
        "<<<ACTION\\s*(.*?)\\s*ACTION>>>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    fun parse(rawText: String): ParsedNikoReply {
        val actions = mutableListOf<NikoAction>()
        for (match in ACTION_BLOCK_REGEX.findAll(rawText)) {
            val jsonStr = match.groupValues[1].trim()
            parseSingleAction(jsonStr)?.let(actions::add)
        }
        val cleaned = rawText
            .replace(ACTION_BLOCK_REGEX, "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        return ParsedNikoReply(
            visibleText = cleaned.ifEmpty { rawText.trim() },
            actions = actions
        )
    }

    private fun parseSingleAction(jsonStr: String): NikoAction? {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val typeStr = obj.optString("type", "").lowercase()
        val type = when (typeStr) {
            "whatsapp", "wa" -> NikoActionType.WHATSAPP
            "sms", "message" -> NikoActionType.SMS
            "call", "dial", "phone" -> NikoActionType.CALL
            "alarm" -> NikoActionType.ALARM
            "calendar", "event" -> NikoActionType.CALENDAR
            "save_memory", "memory", "save" -> NikoActionType.SAVE_MEMORY
            else -> return null
        }
        val hour = if (obj.has("hour") && !obj.isNull("hour")) obj.optInt("hour", -1).takeIf { it in 0..23 } else null
        val minute = if (obj.has("minute") && !obj.isNull("minute")) obj.optInt("minute", -1).takeIf { it in 0..59 } else null
        val dateMs = if (obj.has("date_ms") && !obj.isNull("date_ms")) obj.optLong("date_ms", -1L).takeIf { it > 0L } else null

        return NikoAction(
            type = type,
            recipient = obj.optString("recipient", "").trim(),
            phone = obj.optString("phone", "").trim(),
            text = obj.optString("text", "").trim(),
            title = obj.optString("title", "").trim(),
            hour = hour,
            minute = minute,
            dateEpochMs = dateMs
        )
    }
}
