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

        if (spans.isEmpty()) {
            UNCLOSED_FENCED_RE.find(content)?.let { m ->
                val lang = m.groupValues[1].lowercase().let { if (it == "js") "javascript" else it }
                val code = m.groupValues[3].trimEnd()
                spans += Span(m.range.first, m.range.last + 1, MessageSegment.Artifact(lang, defaultTitle(lang), code))
            }
        }

        ARTIFACT_TAG_RE.findAll(content).forEach { m ->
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
<html lang="en"><head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>*{box-sizing:border-box}body{margin:0;padding:12px;display:flex;justify-content:center;align-items:center;min-height:100vh;background:#fff}svg{max-width:100%;height:auto}</style>
$ERROR_HANDLER_SCRIPT
</head><body>$content</body></html>"""

        "javascript" -> """<!DOCTYPE html>
<html lang="en"><head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>*{box-sizing:border-box}body{font-family:system-ui,-apple-system,sans-serif;padding:16px;margin:0;background:#fff;color:#111;line-height:1.6}pre,code{font-family:monospace;background:#f5f5f5;padding:2px 6px;border-radius:4px}</style>
$ERROR_HANDLER_SCRIPT
</head><body><script>
try{
$content
}catch(e){showError(e);}
</script></body></html>"""

        else -> {
            val trimmed = content.trimStart()
            if (isFullPage(trimmed)) {
                // Full HTML document — inject viewport + error handler if not present
                injectIntoFullPage(trimmed)
            } else {
                // Partial HTML — wrap in a full-featured shell
                """<!DOCTYPE html>
<html lang="en"><head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=5">
<script src="https://cdn.tailwindcss.com"></script>
<style>
*,*::before,*::after{box-sizing:border-box}
html{-webkit-text-size-adjust:100%}
body{margin:0;padding:16px;font-family:system-ui,-apple-system,'Segoe UI',sans-serif;line-height:1.6;color:#111827;background:#fff;-webkit-font-smoothing:antialiased}
img,video,canvas,svg{max-width:100%;height:auto}
a{color:#6d28d9;text-decoration:underline}
h1{font-size:1.75rem;font-weight:700;margin:.5rem 0 1rem}
h2{font-size:1.375rem;font-weight:600;margin:.5rem 0 .75rem}
h3{font-size:1.125rem;font-weight:600;margin:.25rem 0 .5rem}
p{margin:0 0 .75rem}
ul,ol{padding-left:1.5rem;margin:0 0 .75rem}
table{border-collapse:collapse;width:100%}
th,td{border:1px solid #e5e7eb;padding:6px 10px;text-align:left}
th{background:#f9fafb;font-weight:600}
input,textarea,select,button{font-family:inherit}
</style>
$ERROR_HANDLER_SCRIPT
</head><body>
$content
</body></html>"""
            }
        }
    }

    private fun isFullPage(html: String): Boolean {
        val h = html.lowercase()
        return h.startsWith("<!doctype") || h.startsWith("<html")
    }

    private fun injectIntoFullPage(html: String): String {
        // Inject viewport meta if missing
        val withViewport = if (!html.contains("viewport", ignoreCase = true)) {
            html.replace(
                Regex("<head[^>]*>", RegexOption.IGNORE_CASE),
                "$0\n<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">",
            )
        } else html

        // Inject error handler before </head> if not already present
        return if (!withViewport.contains("window.onerror", ignoreCase = true)) {
            withViewport.replace(
                Regex("</head>", RegexOption.IGNORE_CASE),
                "$ERROR_HANDLER_SCRIPT\n</head>",
            )
        } else withViewport
    }

    private val ERROR_HANDLER_SCRIPT = """<script>
function showError(e){
  var msg=e instanceof Error?e.message:String(e);
  var d=document.createElement('div');
  d.style.cssText='position:fixed;bottom:0;left:0;right:0;padding:12px 16px;background:#fef2f2;border-top:2px solid #fca5a5;color:#991b1b;font-family:monospace;font-size:12px;z-index:9999;white-space:pre-wrap;max-height:40%;overflow:auto';
  d.textContent='⚠ '+msg;
  document.body&&document.body.appendChild(d);
}
window.onerror=function(m,s,l,c,e){showError(e||m);return true};
window.addEventListener('unhandledrejection',function(e){showError(e.reason)});
</script>"""

    private fun defaultTitle(type: String) = when (type) {
        "html" -> "HTML Preview"
        "svg" -> "SVG"
        "javascript", "js" -> "JavaScript"
        "css" -> "CSS"
        else -> type.uppercase()
    }
}
