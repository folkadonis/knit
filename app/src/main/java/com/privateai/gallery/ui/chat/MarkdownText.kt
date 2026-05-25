package com.privateai.gallery.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.privateai.gallery.ui.theme.KnitTheme

/**
 * Minimal in-house markdown renderer. Handles the subset that models actually
 * emit constantly: fenced code blocks (```), inline code (`x`), bold (**x**),
 * italic (*x*). Headings, links, tables, and nested formatting are NOT parsed
 * — they fall through as plain text. That's intentional: the parser stays
 * small and predictable, and any partial markdown still mid-stream (e.g.
 * "**bo" while the closing "**" hasn't arrived) renders unstyled until the
 * closing marker shows up.
 */

private sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Code(val code: String, val language: String?) : MdBlock
}

private val CODE_FENCE = Regex("(?s)```([a-zA-Z0-9_+\\-]*)\\n?(.*?)```")

private fun parseBlocks(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    var lastEnd = 0
    CODE_FENCE.findAll(text).forEach { match ->
        val before = text.substring(lastEnd, match.range.first)
        if (before.isNotBlank()) blocks += MdBlock.Paragraph(before.trim('\n'))
        blocks += MdBlock.Code(
            code = match.groupValues[2].trimEnd('\n'),
            language = match.groupValues[1].ifEmpty { null },
        )
        lastEnd = match.range.last + 1
    }
    val tail = text.substring(lastEnd)
    if (tail.isNotBlank()) blocks += MdBlock.Paragraph(tail.trim('\n'))
    if (blocks.isEmpty()) blocks += MdBlock.Paragraph(text)
    return blocks
}

private fun buildInline(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        // **bold**
        if (i + 1 < text.length && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", startIndex = i + 2)
            if (end != -1) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        // `code`
        if (text[i] == '`') {
            val end = text.indexOf('`', startIndex = i + 1)
            if (end != -1) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        // *italic* — single asterisk, not part of **. Don't match across newlines.
        if (text[i] == '*' && (i + 1 >= text.length || text[i + 1] != '*')) {
            val end = text.indexOf('*', startIndex = i + 1)
            if (end != -1 && !text.substring(i + 1, end).contains('\n') &&
                text.substring(i + 1, end).isNotBlank()
            ) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

@Composable
fun MarkdownText(
    text: String,
    baseStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(text) { parseBlocks(text) }
    Column(modifier = modifier) {
        blocks.forEachIndexed { idx, block ->
            if (idx > 0) Spacer(Modifier.height(6.dp))
            when (block) {
                is MdBlock.Paragraph -> Text(
                    text = buildInline(block.text),
                    style = baseStyle,
                )
                is MdBlock.Code -> CodeBlock(block.code, block.language, baseStyle.color)
            }
        }
    }
}

@Composable
private fun CodeBlock(code: String, language: String?, fallbackColor: androidx.compose.ui.graphics.Color) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(KnitTheme.colors.linen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        if (language != null) {
            Text(
                text = language,
                style = KnitTheme.typography.overline,
                color = KnitTheme.colors.smoke,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Text(
            text = code,
            style = KnitTheme.typography.body.copy(
                fontFamily = FontFamily.Monospace,
                color = KnitTheme.colors.ink.takeIf { it.alpha > 0f } ?: fallbackColor,
            ),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        )
    }
}
