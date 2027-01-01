package com.alisalah.mind.data.niko

import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.CapturedEventEntity
import com.alisalah.mind.data.local.PersonProfileEntity
import com.alisalah.mind.data.rag.ArabicTextNormalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NikoContextBuilder {

    fun buildPersonaAndDeviceContext(
        question: String,
        settings: AppSettingsState,
        people: List<PersonProfileEntity>,
        recentEvents: List<CapturedEventEntity>,
        deviceSummary: String?
    ): String {
        if (!settings.nikoEnabled) return ""
        val normQ = ArabicTextNormalizer.normalize(question)

        // Prioritize people mentioned in the question, plus top frequent contacts
        val mentionedPeople = people.filter { p ->
            val np = ArabicTextNormalizer.normalize(p.name)
            np.length >= 2 && (normQ.contains(np) || np.split(' ').any { part -> part.length >= 3 && normQ.contains(part) })
        }
        val topPeople = people
            .filter { it.id !in mentionedPeople.map { m -> m.id } }
            .sortedByDescending { it.interactionCount }
            .take(6)
        val chosenPeople = (mentionedPeople + topPeople).take(10)

        // Prioritize notifications matching query or sender, plus latest few
        val matchedEvents = recentEvents.filter { ev ->
            val ns = ArabicTextNormalizer.normalize("${ev.senderName} ${ev.messageText}")
            ArabicTextNormalizer.tokenize(question).any { t -> ns.contains(t) }
        }.take(6)
        val latestEvents = recentEvents
            .filter { it.id !in matchedEvents.map { m -> m.id } }
            .take(6)
        val chosenEvents = (matchedEvents + latestEvents).take(10)

        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)

        return buildString {
            append("=== ملف شخصية المستخدم (وضع نيكو) ===\n")
            if (settings.userName.isNotBlank()) append("الاسم: ${settings.userName}\n")
            if (settings.userBio.isNotBlank()) append("نبذة عنه: ${settings.userBio}\n")
            if (settings.defaultDialect.isNotBlank()) append("أسلوبه/لهجته المفضلة: ${settings.defaultDialect}\n")
            if (settings.communicationStyleSamples.isNotBlank()) {
                append("عينات من أسلوب كلامه الحقيقي (قلّد هذا الأسلوب عند صياغة الرسائل):\n")
                append(settings.communicationStyleSamples.trim().take(600)).append("\n")
            }

            if (chosenPeople.isNotEmpty()) {
                append("\n=== أشخاص يعرفهم المستخدم وأسلوب مراسلتهم ===\n")
                chosenPeople.forEach { p ->
                    append("- ${p.name}")
                    if (p.phone.isNotBlank()) append(" | هاتف: ${p.phone}")
                    if (p.relationship.isNotBlank()) append(" | العلاقة: ${p.relationship}")
                    if (p.preferredTone.isNotBlank()) append(" | أسلوبك معه: ${p.preferredTone}")
                    if (p.interactionCount > 0) append(" | تواصل: ${p.interactionCount}")
                    if (p.notes.isNotBlank()) append(" | ملاحظة: ${p.notes}")
                    if (p.styleSamples.isNotBlank()) append(" | مثال ردك له: ${p.styleSamples.take(120)}")
                    if (p.lastMessagePreview.isNotBlank()) append(" | آخر رسالة: ${p.lastMessagePreview.take(90)}")
                    append("\n")
                }
            }

            if (chosenEvents.isNotEmpty()) {
                append("\n=== أحدث الرسائل والإشعارات الواردة (بعد التصفية الآمنة) ===\n")
                chosenEvents.forEach { ev ->
                    append("- [${fmt.format(Date(ev.timestamp))}] (${ev.appLabel}) ${ev.senderName}: ${ev.messageText.take(180)}\n")
                }
            }

            if (!deviceSummary.isNullOrBlank()) {
                append("\n=== حالة الهاتف ===\n$deviceSummary\n")
            }
            append("---\n")
        }
    }

    fun buildNikoActionInstruction(): String {
        return """

إمكانيات «نيكو» (تنفيذ أفعال الهاتف بتأكيد المستخدم):
إذا طلب المستخدم صراحةً إرسال رسالة واتساب، رسالة SMS، الاتصال بشخص، ضبط منبّه، إضافة موعد، أو حفظ معلومة عن نفسه/شخص، أضف في نهاية ردك الكتلة التالية (واحدة فقط لكل فعل) بصيغة JSON صالحة ليظهر للمستخدم زر تأكيد جاهز (لن يُنفّذ شيء إلا بعد ضغطة المستخدم):
<<<ACTION
{"type":"whatsapp","recipient":"الاسم","phone":"الرقم_إن_وجد","text":"نص الرسالة بأسلوب المستخدم"}
ACTION>>>
الأنواع المتاحة:
- whatsapp / sms: {"type":"whatsapp|sms","recipient":"...","phone":"...","text":"..."}
- call: {"type":"call","recipient":"...","phone":"..."}
- alarm: {"type":"alarm","title":"...","hour":7,"minute":30}
- calendar: {"type":"calendar","title":"...","text":"التفاصيل"}
- save_memory: {"type":"save_memory","title":"...","text":"المعلومة للحفظ"}
لا تُضف كتلة ACTION إلا إذا طلب المستخدم فعلاً إجراء مهمة!
        """.trimIndent()
    }
}
