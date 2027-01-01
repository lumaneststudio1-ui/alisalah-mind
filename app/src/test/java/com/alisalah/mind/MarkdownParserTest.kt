package com.alisalah.mind

import com.alisalah.mind.ui.components.MarkdownBlock
import com.alisalah.mind.ui.components.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesHeadingsBulletsAndCodeBlocks() {
        val md = """
            ## العنوان
            - نقطة أولى
            فقرة عادية [مصدر 1]
            ```kotlin
            val x = 42
            ```
        """.trimIndent()
        val blocks = MarkdownParser.parseBlocks(md)
        assertEquals(4, blocks.size)
        assertEquals(2, (blocks[0] as MarkdownBlock.Paragraph).headingLevel)
        assertTrue((blocks[1] as MarkdownBlock.Paragraph).isBullet)
        assertEquals("kotlin", (blocks[3] as MarkdownBlock.CodeBlock).language)
        assertEquals("val x = 42", (blocks[3] as MarkdownBlock.CodeBlock).code)
    }
}
