package com.alisalah.mind

import com.alisalah.mind.data.ingest.WebArticleExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebArticleExtractorTest {

    @Test
    fun stripsScriptsStylesAndDecodesEntities() {
        val html = """
            <html>
              <head>
                <title>مقال عن الذكاء الاصطناعي &amp; المعرفة</title>
                <style>.hide{display:none}</style>
              </head>
              <body>
                <nav>قائمة رئيسية لا نريدها</nav>
                <script>alert("noise")</script>
                <article>
                  <h1>عنوان المقال</h1>
                  <p>هذا محتوى المقال الحقيقي &quot;المهم&quot;.</p>
                </article>
                <footer>حقوق النشر</footer>
              </body>
            </html>
        """.trimIndent()
        val parsed = WebArticleExtractor.parseHtml(html, "https://example.com")
        assertEquals("مقال عن الذكاء الاصطناعي & المعرفة", parsed.title)
        assertTrue(parsed.content.contains("عنوان المقال"))
        assertTrue(parsed.content.contains("\"المهم\""))
        assertFalse(parsed.content.contains("alert"))
        assertFalse(parsed.content.contains("حقوق النشر"))
    }
}
