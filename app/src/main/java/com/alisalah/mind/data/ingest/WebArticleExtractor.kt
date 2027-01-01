package com.alisalah.mind.data.ingest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset

data class WebArticle(
    val url: String,
    val title: String,
    val content: String
)

object WebArticleExtractor {

    private const val MAX_BYTES = 2 * 1024 * 1024 // 2 MB cap
    private const val TIMEOUT_MS = 18_000

    suspend fun fetch(rawUrl: String): Result<WebArticle> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeUrl(rawUrl)
                ?: throw IllegalArgumentException("الرابط غير صالح — تأكد من بدئه بـ http:// أو https://")

            var currentUrl = normalizedUrl
            var redirects = 0
            var html: String? = null

            while (redirects <= 5) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"
                    )
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "ar,en;q=0.8")
                }
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location")
                            ?: throw IllegalStateException("تحويل رابط بلا وجهة ($code)")
                        currentUrl = URL(URL(currentUrl), loc).toString()
                        redirects++
                        continue
                    }
                    if (code !in 200..299) {
                        throw IllegalStateException("فشل فتح الرابط (رمز $code)")
                    }
                    val contentType = conn.contentType.orEmpty().lowercase()
                    val charset = extractCharset(contentType) ?: Charsets.UTF_8
                    val bytes = readCapped(conn.inputStream, MAX_BYTES)
                    html = String(bytes, charset)
                    break
                } finally {
                    conn.disconnect()
                }
            }

            val body = html ?: throw IllegalStateException("تجاوز الرابط عدد التحويلات المسموح بها")
            val parsed = parseHtml(body, fallbackUrl = currentUrl)
            if (parsed.content.length < 20) {
                throw IllegalStateException("لم أتمكن من استخراج نص كافٍ من الصفحة (قد تعتمد على JavaScript). جرّب نسخ النص ولصقه كملاحظة.")
            }
            parsed
        }
    }

    fun normalizeUrl(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val withScheme = if (t.startsWith("http://", true) || t.startsWith("https://", true)) t
        else if (t.contains('.') && !t.contains(' ')) "https://$t"
        else return null
        return runCatching {
            val u = URL(withScheme)
            if (u.protocol == "http" || u.protocol == "https") u.toString() else null
        }.getOrNull()
    }

    fun parseHtml(html: String, fallbackUrl: String = ""): WebArticle {
        val titleMatch = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)
        val rawTitle = titleMatch?.groupValues?.get(1)?.let(::decodeEntities)
            ?.replace(Regex("\\s+"), " ")?.trim()
            .orEmpty()

        val metaDesc = Regex(
            "<meta[^>]+name=[\"']description[\"'][^>]+content=[\"']([^\"']*)[\"']",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.get(1)?.let(::decodeEntities)?.trim().orEmpty()

        // Drop non-content blocks
        var cleaned = html
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("<script\\b[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<style\\b[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<noscript\\b[^>]*>.*?</noscript>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<svg\\b[^>]*>.*?</svg>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<nav\\b[^>]*>.*?</nav>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<footer\\b[^>]*>.*?</footer>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")

        // Preserve logical line breaks for block tags
        cleaned = cleaned
            .replace(Regex("</?(p|div|br|li|tr|h[1-6]|article|section|blockquote)\\b[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")

        val text = decodeEntities(cleaned)
            .lines()
            .map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        val finalContent = buildString {
            if (metaDesc.isNotBlank() && !text.startsWith(metaDesc.take(30))) {
                append(metaDesc).append("\n\n")
            }
            append(text)
        }.trim().take(60_000)

        val finalTitle = rawTitle.ifBlank {
            runCatching { URL(fallbackUrl).host }.getOrDefault("صفحة ويب")
        }.take(90)

        return WebArticle(
            url = fallbackUrl,
            title = finalTitle,
            content = finalContent
        )
    }

    private fun decodeEntities(input: String): String {
        return input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&raquo;", "»")
            .replace("&laquo;", "«")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
    }

    private fun extractCharset(contentType: String): Charset? {
        val match = Regex("charset=([a-zA-Z0-9._-]+)").find(contentType) ?: return null
        return runCatching { Charset.forName(match.groupValues[1]) }.getOrNull()
    }

    private fun readCapped(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        stream.use { input ->
            while (total < maxBytes) {
                val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
        }
        return out.toByteArray()
    }
}
