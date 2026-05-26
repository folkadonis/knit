package com.privateai.gallery.ui.chat

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.privateai.gallery.ui.theme.KnitTheme

// Minimal in-house markdown renderer. Handles the subset that models actually
// emit constantly: fenced code blocks, inline code, bold, italic, #/##/###
// headings, and bullet (-, *, +) or numbered (N.) lists.
//
// NOT parsed: links, tables, blockquotes, horizontal rules, nested lists, or
// setext-style underlined headings. They fall through as plain text. The
// parser is intentionally small and streaming-tolerant: any partial markdown
// still mid-stream renders unstyled until its closer arrives.

private sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Code(val code: String, val language: String?) : MdBlock
    data class Heading(val text: String, val level: Int) : MdBlock
    data class BulletList(val items: List<String>) : MdBlock
    /** Items are (originalNumber, text) so we don't renumber 1, 3, 5 → 1, 2, 3. */
    data class NumberedList(val items: List<Pair<Int, String>>) : MdBlock
}

private val CODE_FENCE = Regex("(?s)```([a-zA-Z0-9_+\\-]*)\\n?(.*?)```")
private val HEADING = Regex("^(#{1,3}) +(.+)$")
private val BULLET = Regex("^[\\-*+] +(.+)$")
private val NUMBERED = Regex("^(\\d+)\\. +(.+)$")

private fun parseBlocks(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    var lastEnd = 0
    CODE_FENCE.findAll(text).forEach { match ->
        val before = text.substring(lastEnd, match.range.first)
        if (before.isNotBlank()) blocks += parseTextBlocks(before)
        blocks += MdBlock.Code(
            code = match.groupValues[2].trimEnd('\n'),
            language = match.groupValues[1].ifEmpty { null },
        )
        lastEnd = match.range.last + 1
    }
    val tail = text.substring(lastEnd)
    if (tail.isNotBlank()) blocks += parseTextBlocks(tail)
    if (blocks.isEmpty()) blocks += MdBlock.Paragraph(text)
    return blocks
}

/** Within a prose chunk (no code fences), split into heading / list / paragraph blocks. */
private fun parseTextBlocks(text: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val lines = text.trim('\n').lines()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        when {
            line.isBlank() -> i++
            HEADING.matches(line) -> {
                val m = HEADING.find(line)!!
                out += MdBlock.Heading(m.groupValues[2].trim(), m.groupValues[1].length)
                i++
            }
            BULLET.matches(line) -> {
                val items = mutableListOf<String>()
                while (i < lines.size && BULLET.matches(lines[i])) {
                    items += BULLET.find(lines[i])!!.groupValues[1].trim()
                    i++
                }
                out += MdBlock.BulletList(items)
            }
            NUMBERED.matches(line) -> {
                val items = mutableListOf<Pair<Int, String>>()
                while (i < lines.size && NUMBERED.matches(lines[i])) {
                    val m = NUMBERED.find(lines[i])!!
                    items += m.groupValues[1].toInt() to m.groupValues[2].trim()
                    i++
                }
                out += MdBlock.NumberedList(items)
            }
            else -> {
                val para = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank() &&
                    !HEADING.matches(lines[i]) &&
                    !BULLET.matches(lines[i]) &&
                    !NUMBERED.matches(lines[i])
                ) {
                    para += lines[i]
                    i++
                }
                if (para.isNotEmpty()) out += MdBlock.Paragraph(para.joinToString("\n"))
            }
        }
    }
    return out
}

private val URL_REGEX = Regex("https?://[\\w\\d./%?#&=+:_~@!$'()*,;-]+")
private val MD_LINK = Regex("\\[([^\\]]+)\\]\\(([^)\\s]+)\\)")

private fun buildInline(text: String, linkColor: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    val linkStyle = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
    while (i < text.length) {
        // [label](url) — markdown link
        if (text[i] == '[') {
            val m = MD_LINK.find(text, startIndex = i)
            if (m != null && m.range.first == i) {
                withLink(
                    LinkAnnotation.Url(
                        m.groupValues[2],
                        TextLinkStyles(style = linkStyle),
                    )
                ) {
                    append(m.groupValues[1])
                }
                i = m.range.last + 1
                continue
            }
        }
        // Bare http(s) URL
        if ((text[i] == 'h' || text[i] == 'H') &&
            (text.regionMatches(i, "http://", 0, 7, ignoreCase = true) ||
                text.regionMatches(i, "https://", 0, 8, ignoreCase = true))
        ) {
            val m = URL_REGEX.find(text, startIndex = i)
            if (m != null && m.range.first == i) {
                val url = m.value.trimEnd('.', ',', ';', ':', ')', ']', '}', '!', '?')
                withLink(
                    LinkAnnotation.Url(
                        url,
                        TextLinkStyles(style = linkStyle),
                    )
                ) {
                    append(url)
                }
                i = i + url.length
                continue
            }
        }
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
    val linkColor = KnitTheme.colors.brandPrimary
    val blocks = remember(text) { parseBlocks(text) }
    Column(modifier = modifier) {
        blocks.forEachIndexed { idx, block ->
            if (idx > 0) Spacer(Modifier.height(6.dp))
            when (block) {
                is MdBlock.Paragraph -> Text(
                    text = buildInline(block.text, linkColor),
                    style = baseStyle,
                )
                is MdBlock.Code -> CodeBlock(block.code, block.language, baseStyle.color)
                is MdBlock.Heading -> Text(
                    text = buildInline(block.text, linkColor),
                    style = baseStyle.copy(
                        fontSize = baseStyle.fontSize * when (block.level) {
                            1 -> 1.5f; 2 -> 1.3f; else -> 1.1f
                        },
                        fontWeight = FontWeight.Bold,
                    ),
                )
                is MdBlock.BulletList -> Column {
                    block.items.forEach { item ->
                        ListItemRow(prefix = "•  ", item = item, baseStyle = baseStyle, linkColor = linkColor)
                    }
                }
                is MdBlock.NumberedList -> Column {
                    block.items.forEach { (num, item) ->
                        ListItemRow(prefix = "$num.  ", item = item, baseStyle = baseStyle, linkColor = linkColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun ListItemRow(prefix: String, item: String, baseStyle: TextStyle, linkColor: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Text(prefix, style = baseStyle)
        Text(
            text = buildInline(item, linkColor),
            style = baseStyle,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CodeBlock(code: String, language: String?, fallbackColor: androidx.compose.ui.graphics.Color) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(KnitTheme.colors.linen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        // Header row: language tag on the left, Copy action on the right.
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language ?: "",
                style = KnitTheme.typography.overline,
                color = KnitTheme.colors.smoke,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Copy",
                style = KnitTheme.typography.overline,
                color = KnitTheme.colors.brandPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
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
