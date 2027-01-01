package com.alisalah.mind.data.ingest

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Pure lightweight extractor for Office Open XML files (.docx, .xlsx, .pptx)
 * using ZipInputStream + XmlPullParser with zero third-party dependencies.
 */
object OfficeDocExtractor {

    fun extractDocx(inputStream: InputStream): String {
        val entries = readZipEntries(inputStream) { name -> name == "word/document.xml" }
        val docXml = entries["word/document.xml"] ?: return ""
        return parseDocxXml(docXml)
    }

    fun extractXlsx(inputStream: InputStream): String {
        val entries = readZipEntries(inputStream) { name ->
            name == "xl/sharedStrings.xml" || (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
        }
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings).orEmpty()
        val sheets = entries.entries
            .filter { it.key.startsWith("xl/worksheets/sheet") }
            .sortedBy { it.key }
        if (sheets.isEmpty()) return ""

        return buildString {
            sheets.forEachIndexed { idx, (_, xml) ->
                if (sheets.size > 1) append("## ورقة ${idx + 1}\n")
                append(parseWorksheetXml(xml, sharedStrings))
                if (idx < sheets.lastIndex) append("\n\n")
            }
        }.trim()
    }

    fun extractPptx(inputStream: InputStream): String {
        val slides = readZipEntries(inputStream) { name ->
            name.startsWith("ppt/slides/slide") && name.endsWith(".xml")
        }.entries.sortedBy { extractTrailingNumber(it.key) }

        if (slides.isEmpty()) return ""
        return buildString {
            slides.forEachIndexed { idx, (_, xml) ->
                val text = parseParagraphTextNodes(xml, localTag = "t", paragraphTag = "p")
                if (text.isNotBlank()) {
                    append("### شريحة ${idx + 1}\n")
                    append(text)
                    append("\n\n")
                }
            }
        }.trim()
    }

    private fun readZipEntries(
        inputStream: InputStream,
        filter: (String) -> Boolean
    ): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && filter(entry.name)) {
                    result[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return result
    }

    private fun parseDocxXml(xmlBytes: ByteArray): String {
        val parser = newParser(xmlBytes)
        val sb = StringBuilder()
        var inText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "t" -> inText = true
                        "tab" -> sb.append('\t')
                        "br" -> sb.append('\n')
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText) sb.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "t" -> inText = false
                        "p" -> sb.append('\n')
                        "tc" -> sb.append(" | ")
                        "tr" -> sb.append('\n')
                    }
                }
            }
            event = parser.next()
        }
        return sb.toString().replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val parser = newParser(xmlBytes)
        val strings = mutableListOf<String>()
        var inSi = false
        var inT = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "si" -> {
                            inSi = true
                            current.clear()
                        }
                        "t" -> if (inSi) inT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi && inT) current.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "t" -> inT = false
                        "si" -> {
                            inSi = false
                            strings.add(current.toString())
                        }
                    }
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun parseWorksheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): String {
        val parser = newParser(xmlBytes)
        val rows = mutableListOf<String>()
        var currentRow = mutableListOf<String>()
        var cellType: String? = null
        var inValue = false
        var inInlineText = false
        val valueBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "row" -> currentRow = mutableListOf()
                        "c" -> {
                            cellType = parser.getAttributeValue(null, "t")
                            valueBuf.clear()
                        }
                        "v" -> inValue = true
                        "t" -> inInlineText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineText) valueBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "v" -> inValue = false
                        "t" -> inInlineText = false
                        "c" -> {
                            val raw = valueBuf.toString().trim()
                            val resolved = if (cellType == "s") {
                                raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                            } else raw
                            if (resolved.isNotBlank()) currentRow.add(resolved)
                            cellType = null
                        }
                        "row" -> {
                            if (currentRow.isNotEmpty()) {
                                rows.add(currentRow.joinToString(" | "))
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows.joinToString("\n")
    }

    private fun parseParagraphTextNodes(xmlBytes: ByteArray, localTag: String, paragraphTag: String): String {
        val parser = newParser(xmlBytes)
        val sb = StringBuilder()
        var inText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> if (localName(parser.name) == localTag) inText = true
                XmlPullParser.TEXT -> if (inText) sb.append(parser.text)
                XmlPullParser.END_TAG -> {
                    val name = localName(parser.name)
                    if (name == localTag) inText = false
                    else if (name == paragraphTag) sb.append('\n')
                }
            }
            event = parser.next()
        }
        return sb.toString().replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun newParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), "UTF-8")
        }
    }

    private fun localName(tag: String?): String {
        if (tag == null) return ""
        val colon = tag.indexOf(':')
        return if (colon >= 0) tag.substring(colon + 1) else tag
    }

    private fun extractTrailingNumber(name: String): Int {
        return Regex("(\\d+)\\.xml$").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
