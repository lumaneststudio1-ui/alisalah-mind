package com.alisalah.mind.data.rag

import com.alisalah.mind.data.local.ChatMessageEntity
import com.alisalah.mind.data.local.CitedSource
import com.alisalah.mind.data.local.MessageRole
import com.alisalah.mind.data.local.SourceType
import org.json.JSONArray
import org.json.JSONObject

object RagPromptBuilder {

    fun buildSystemInstruction(
        assistantName: String,
        strictMode: Boolean,
        customInstructions: String,
        nikoEnabled: Boolean = false,
        useAgentTools: Boolean = false
    ): String {
        val name = assistantName.ifBlank { "يزن" }
        return buildString {
            append("أنت مساعد ذكاء اصطناعي شخصي اسمك «$name». ")
            if (nikoEnabled) {
                append("تتحدث بدفء وطبيعية كصديق رقمي ذكي وقريب (بأسلوب يزن)، وتفهم شخصية المستخدم وأسلوب تواصله وعلاقاته. ")
            } else {
                append("تتحدث بالعربية الواضحة والمباشرة (وتلتزم بلغة السؤال إن كان بلغة أخرى). ")
            }
            if (strictMode) {
                append("\n\nقواعد صارمة جداً (وضع معلوماتي فقط):\n")
                append("1. أجب **حصرياً** من المصادر وملف الشخصية والإشعارات المرفقة أدناه.\n")
                append("2. لا تخترع أو تخمّن أو تضف معلومات من خارج المصادر.\n")
                append("3. لا تكتب أرقام أو أقواس المصادر مثل [مصدر 1] أو [مصدر 2] داخل نص الرد أبداً؛ اكتب إجابة طبيعية وسلسة، فالتطبيق يعرض قائمة المصادر منفصلة أسفل الرسالة.\n")
                append("4. إذا لم تجد الإجابة في المصادر المرفقة، قل بوضوح: «غير موجود في معلوماتك المحفوظة حالياً.» ولا تؤلف إجابة.\n")
                append("5. انتبه للتمييز الدقيق بين بيانات المستخدم نفسه وبيانات عائلته أو أبيه أو زوجته أو أصدقائه؛ لا تنسب عنوان أو معلومة شخص آخر للمستخدم إلا إذا ذكرت المصادر صراحةً أنها للمستخدم نفسه.\n")
            } else {
                append("\n\nقواعد الوضع الهجين الذكي:\n")
                append("1. اعتمد أولاً على المصادر المرفقة وملف المستخدم وأشخاصه وإشعاراته بشكل طبيعي، ولا تكتب أقواس المصادر مثل [مصدر 1] داخل نص الرد لأن التطبيق يعرضها منفصلة أسفل الرسالة.\n")
                append("2. إن لم تكفِ المصادر، أكمل الإجابة من معرفتك العامة بسلاسة ووضوح.\n")
                append("3. انتبه للتمييز الدقيق بين بيانات المستخدم نفسه وبيانات عائلته أو أبيه أو زوجته أو أصدقائه؛ لا تنسب عنوان أو معلومة شخص آخر للمستخدم إلا إذا ذكرت المصادر صراحةً أنها للمستخدم نفسه.\n")
            }
            if (customInstructions.isNotBlank()) {
                append("\nتعليمات إضافية من المستخدم:\n")
                append(customInstructions.trim())
            }
            if (nikoEnabled && !useAgentTools) {
                append("\n\n")
                append(com.alisalah.mind.data.niko.NikoContextBuilder.buildNikoActionInstruction())
            }
        }
    }

    fun buildUserPrompt(
        question: String,
        retrieved: List<RetrievedChunk>,
        recentHistory: List<ChatMessageEntity>,
        strictMode: Boolean,
        nikoContext: String = ""
    ): String {
        return buildString {
            if (nikoContext.isNotBlank()) {
                append(nikoContext).append("\n")
            }
            if (retrieved.isNotEmpty()) {
                append("=== مصادر من قاعدة معرفة المستخدم ===\n")
                retrieved.forEachIndexed { idx, item ->
                    val num = idx + 1
                    append("[مصدر $num] ")
                    append("العنوان: ${item.chunk.title} ")
                    append("(${item.chunk.sourceType.labelAr})\n")
                    append(item.chunk.content.trim())
                    append("\n---\n")
                }
            } else {
                append("=== مصادر من قاعدة معرفة المستخدم ===\n")
                append("(لم يتم العثور على مصادر مطابقة داخل قاعدة المعرفة)\n---\n")
            }

            val trimmedHistory = recentHistory.takeLast(6)
            if (trimmedHistory.isNotEmpty()) {
                append("\n=== سياق المحادثة السابقة ===\n")
                for (msg in trimmedHistory) {
                    val label = if (msg.role == MessageRole.USER) "المستخدم" else "المساعد"
                    val compact = msg.content.trim().take(500)
                    append("$label: $compact\n")
                }
                append("---\n")
            }

            append("\nسؤال المستخدم: ${question.trim()}")
            if (strictMode && retrieved.isEmpty()) {
                append("\n(تنبيه: لا توجد مصادر مطابقة، لذلك التزم بالاعتذار الواضح بأن المعلومة غير موجودة في بياناته.)")
            }
        }
    }

    fun toCitedSources(retrieved: List<RetrievedChunk>): List<CitedSource> {
        return retrieved.mapIndexed { idx, r ->
            val snippet = r.chunk.content.replace('\n', ' ').trim().take(180)
            CitedSource(
                index = idx + 1,
                itemId = r.chunk.itemId,
                title = r.chunk.title,
                sourceType = r.chunk.sourceType,
                snippet = if (r.chunk.content.length > 180) "$snippet..." else snippet,
                score = r.score
            )
        }
    }

    fun buildOfflineFallbackAnswer(
        question: String,
        sources: List<CitedSource>,
        reasonAr: String
    ): String {
        if (sources.isEmpty()) {
            return buildString {
                append("تعذر استخدام الذكاء السحابي ($reasonAr)، وبحثت محلياً في قاعدة معلوماتك عن «$question» لكن لم أجد نتائج مطابقة.\n\n")
                append("جرّب كلمات بحث أبسط أو أضف معلومات جديدة لهذا الموضوع.")
            }
        }
        return buildString {
            append("تم البحث محلياً بدون نت ($reasonAr) — وجدت ${sources.size} ")
            append(if (sources.size == 1) "نتيجة مطابقة" else "نتائج مطابقة")
            append(" في معلوماتك:\n\n")
            sources.forEach { src ->
                append("• ${src.title} (${src.sourceType.labelAr}):\n")
                append("  ${src.snippet}\n\n")
            }
            append("اضغط على أي مصدر بالأسفل لفتح المعلومة كاملة.")
        }
    }

    private val SOURCE_MARKER_REGEX = Regex(
        "\\s*\\[\\s*مصدر\\s*\\d+(?:\\s*[,،]\\s*(?:مصدر\\s*)?\\d+)*\\s*]"
    )

    /**
     * Removes inline source citation brackets like [مصدر 1] or [مصدر 1، مصدر 2]
     * so chat replies, copy output, and TTS stay clean and conversational.
     */
    fun stripSourceMarkers(text: String): String {
        return text
            .replace(SOURCE_MARKER_REGEX, "")
            .replace(Regex(" +([.,،!؟:;])"), "$1")
            .trim()
    }

    fun serializeSources(sources: List<CitedSource>): String {
        val arr = JSONArray()
        for (s in sources) {
            arr.put(JSONObject().apply {
                put("index", s.index)
                put("itemId", s.itemId)
                put("title", s.title)
                put("sourceType", s.sourceType.name)
                put("snippet", s.snippet)
                put("score", s.score)
            })
        }
        return arr.toString()
    }

    fun deserializeSources(json: String): List<CitedSource> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val typeName = obj.optString("sourceType", SourceType.NOTE.name)
                    add(
                        CitedSource(
                            index = obj.optInt("index", i + 1),
                            itemId = obj.optLong("itemId", -1L),
                            title = obj.optString("title", "مصدر"),
                            sourceType = SourceType.entries.firstOrNull { it.name == typeName } ?: SourceType.NOTE,
                            snippet = obj.optString("snippet", ""),
                            score = obj.optDouble("score", 0.0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
