package com.alisalah.mind.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alisalah.mind.ui.theme.LocalOneUiDark

sealed class MarkdownBlock {
    data class Paragraph(val text: String, val headingLevel: Int = 0, val isBullet: Boolean = false) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
}

object MarkdownParser {
    fun parseBlocks(raw: String): List<MarkdownBlock> {
        val lines = raw.replace("\r\n", "\n").lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var inCode = false
        var codeLang = ""
        val codeBuf = mutableListOf<String>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (!inCode) {
                    inCode = true
                    codeLang = trimmed.removePrefix("```").trim()
                    codeBuf.clear()
                } else {
                    blocks.add(MarkdownBlock.CodeBlock(codeLang, codeBuf.joinToString("\n")))
                    inCode = false
                    codeLang = ""
                }
                continue
            }
            if (inCode) {
                codeBuf.add(line)
                continue
            }
            if (trimmed.isEmpty()) continue
            when {
                trimmed.startsWith("### ") -> blocks.add(MarkdownBlock.Paragraph(trimmed.removePrefix("### ").trim(), headingLevel = 3))
                trimmed.startsWith("## ") -> blocks.add(MarkdownBlock.Paragraph(trimmed.removePrefix("## ").trim(), headingLevel = 2))
                trimmed.startsWith("# ") -> blocks.add(MarkdownBlock.Paragraph(trimmed.removePrefix("# ").trim(), headingLevel = 1))
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") ->
                    blocks.add(MarkdownBlock.Paragraph(trimmed.substring(2).trim(), isBullet = true))
                else -> blocks.add(MarkdownBlock.Paragraph(trimmed))
            }
        }
        if (inCode && codeBuf.isNotEmpty()) {
            blocks.add(MarkdownBlock.CodeBlock(codeLang, codeBuf.joinToString("\n")))
        }
        return blocks
    }
}

@Suppress("DEPRECATION")
@Composable
fun MarkdownRichText(
    markdown: String,
    textColor: Color,
    linkColor: Color,
    modifier: Modifier = Modifier,
    showCursor: Boolean = false,
    onCitationClick: ((Int) -> Unit)? = null,
    onCodeCopied: (() -> Unit)? = null
) {
    val clipboard = LocalClipboardManager.current
    val isDark = LocalOneUiDark.current
    val blocks = remember(markdown) { MarkdownParser.parseBlocks(markdown) }
    val codeBg = if (isDark) Color(0xFF0B0D12) else Color(0xFFEEF1F6)
    val inlineCodeBg = if (isDark) Color(0xFF2E323D) else Color(0xFFE3E8F0)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        blocks.forEachIndexed { idx, block ->
            val isLast = idx == blocks.lastIndex
            when (block) {
                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = codeBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = block.language.ifBlank { "كود" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            clipboard.setText(AnnotatedString(block.code))
                                            onCodeCopied?.invoke()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.ContentCopy,
                                        contentDescription = "نسخ الكود",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "نسخ",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = block.code,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                                color = textColor,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }
                is MarkdownBlock.Paragraph -> {
                    val displayRaw = if (showCursor && isLast) "${block.text} ▍" else block.text
                    val annotated = remember(displayRaw, textColor, linkColor, inlineCodeBg) {
                        buildInlineAnnotated(displayRaw, textColor, linkColor, inlineCodeBg)
                    }
                    val style = when (block.headingLevel) {
                        1 -> MaterialTheme.typography.titleLarge.copy(color = textColor, fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(color = textColor, fontWeight = FontWeight.Bold)
                        3 -> MaterialTheme.typography.titleSmall.copy(color = textColor, fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.bodyLarge.copy(color = textColor)
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        if (block.isBullet) {
                            Text(
                                text = "•",
                                style = style.copy(color = linkColor, fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(end = 7.dp)
                            )
                        }
                        if (onCitationClick != null && annotated.getStringAnnotations("citation", 0, annotated.length).isNotEmpty()) {
                            ClickableText(
                                text = annotated,
                                style = style,
                                onClick = { offset ->
                                    annotated.getStringAnnotations("citation", offset, offset)
                                        .firstOrNull()?.item?.toIntOrNull()?.let(onCitationClick)
                                }
                            )
                        } else {
                            Text(text = annotated, style = style)
                        }
                    }
                }
            }
        }
        if (blocks.isEmpty() && showCursor) {
            Text(text = "▍", style = TextStyle(color = linkColor, fontSize = 16.sp))
        }
    }
}

private val INLINE_TOKEN_REGEX = Regex(
    "(\\*\\*[^*]+\\*\\*|`[^`]+`|\\[مصدر\\s*(\\d+)]|\\*[^*\\n]+\\*)"
)

private fun buildInlineAnnotated(
    text: String,
    baseColor: Color,
    citationColor: Color,
    inlineCodeBg: Color
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (m in INLINE_TOKEN_REGEX.findAll(text)) {
        if (m.range.first > cursor) {
            append(text.substring(cursor, m.range.first))
        }
        val token = m.value
        when {
            token.startsWith("**") && token.endsWith("**") -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(token.removeSurrounding("**"))
                pop()
            }
            token.startsWith("`") && token.endsWith("`") -> {
                pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = inlineCodeBg,
                        color = baseColor,
                        fontSize = 13.5.sp
                    )
                )
                append(" ${token.removeSurrounding("`")} ")
                pop()
            }
            token.startsWith("[مصدر") -> {
                val num = m.groupValues[2]
                pushStringAnnotation(tag = "citation", annotation = num)
                pushStyle(
                    SpanStyle(
                        color = citationColor,
                        fontWeight = FontWeight.Bold,
                        background = citationColor.copy(alpha = 0.14f),
                        fontSize = 12.5.sp
                    )
                )
                append(" $token ")
                pop()
                pop()
            }
            token.startsWith("*") && token.endsWith("*") -> {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(token.removeSurrounding("*"))
                pop()
            }
            else -> append(token)
        }
        cursor = m.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}
