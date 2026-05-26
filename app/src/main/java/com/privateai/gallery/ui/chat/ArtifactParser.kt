package com.privateai.gallery.ui.chat

sealed class MessageSegment {
    data class Text(val content: String) : MessageSegment()
    data class Artifact(
        val type: String,
        val title: String,
        val content: String,
    ) : MessageSegment()
}

data class ArtifactContent(
    val type: String,
    val title: String,
    val content: String,
)

object ArtifactParser {

    private val FENCED_BLOCK_RE = Regex(
        """```(html|svg|javascript|js|css)([^\n]*)?\n([\s\S]*?)```""",
        RegexOption.IGNORE_CASE,
    )

    // Fallback: opening fence with no closing fence — generation was cut off.
    // Captures everything from the opening fence to the end of the string.
    private val UNCLOSED_FENCED_RE = Regex(
        """```(html|svg|javascript|js|css)([^\n]*)?\n([\s\S]+)$""",
        RegexOption.IGNORE_CASE,
    )

    private val ARTIFACT_TAG_RE = Regex(
        """<artifact[^>]*type="([^"]+)"[^>]*(?:title="([^"]+)")?[^>]*>([\s\S]*?)</artifact>""",
        RegexOption.IGNORE_CASE,
    )

    fun hasArtifacts(content: String): Boolean =
        FENCED_BLOCK_RE.containsMatchIn(content) ||
            UNCLOSED_FENCED_RE.containsMatchIn(content) ||
            ARTIFACT_TAG_RE.containsMatchIn(content)

    fun parse(content: String): List<MessageSegment> {
        data class Span(val start: Int, val end: Int, val segment: MessageSegment)

        val spans = mutableListOf<Span>()

        FENCED_BLOCK_RE.findAll(content).forEach { m ->
            val lang = m.groupValues[1].lowercase().let { if (it == "js") "javascript" else it }
            val code = m.groupValues[3].trimEnd()
            val title = defaultTitle(lang)
            spans += Span(m.range.first, m.range.last + 1, MessageSegment.Artifact(lang, title, code))
        }

        // Only try unclosed regex if the closed regex found nothing (avoids double-matching).
        if (spans.isEmpty()) {
            UNCLOSED_FENCED_RE.find(content)?.let { m ->
                val lang = m.groupValues[1].lowercase().let { if (it == "js") "javascript" else it }
                val code = m.groupValues[3].trimEnd()
                spans += Span(m.range.first, m.range.last + 1, MessageSegment.Artifact(lang, defaultTitle(lang), code))
            }
        }

        ARTIFACT_TAG_RE.findAll(content).forEach { m ->
            // Skip if already covered by a fenced block span
            if (spans.none { it.start <= m.range.first && m.range.last < it.end }) {
                val type = m.groupValues[1].lowercase()
                val title = m.groupValues[2].ifBlank { defaultTitle(type) }
                spans += Span(m.range.first, m.range.last + 1, MessageSegment.Artifact(type, title, m.groupValues[3].trim()))
            }
        }

        if (spans.isEmpty()) return listOf(MessageSegment.Text(content))

        spans.sortBy { it.start }
        val result = mutableListOf<MessageSegment>()
        var cursor = 0
        for (span in spans) {
            if (span.start > cursor) {
                val text = content.substring(cursor, span.start).trim()
                if (text.isNotEmpty()) result += MessageSegment.Text(text)
            }
            result += span.segment
            cursor = span.end
        }
        if (cursor < content.length) {
            val tail = content.substring(cursor).trim()
            if (tail.isNotEmpty()) result += MessageSegment.Text(tail)
        }
        return result
    }

    fun wrapForWebView(type: String, content: String): String = when (type) {
        "svg" -> """<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0;display:flex;justify-content:center;align-items:center;min-height:100vh;background:#fff}svg{max-width:100%;height:auto}</style>
</head><body>$content</body></html>"""
        "javascript" -> """<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{font-family:system-ui,sans-serif;padding:16px;margin:0;background:#fff}</style>
</head><body><script>$content</script></body></html>"""
        else -> if (content.trimStart().startsWith("<!")) content
        else """<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{font-family:system-ui,sans-serif;padding:12px;margin:0;background:#fff;color:#111}</style>
</head><body>$content</body></html>"""
    }

    private fun defaultTitle(type: String) = when (type) {
        "html" -> "HTML Preview"
        "svg" -> "SVG"
        "javascript", "js" -> "JavaScript"
        "css" -> "CSS"
        else -> type.uppercase()
    }
}
