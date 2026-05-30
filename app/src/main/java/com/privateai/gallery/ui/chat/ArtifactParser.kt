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
                // Partial HTML — wrap in a full-featured shell with baked-in Tailwind utilities
                // (no CDN dependency, works fully offline)
                """<!DOCTYPE html>
<html lang="en"><head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=5">
<style>
$TAILWIND_CSS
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

    private val TAILWIND_CSS = """
*,*::before,*::after{box-sizing:border-box}
html{-webkit-text-size-adjust:100%}
body{margin:0;padding:16px;font-family:system-ui,-apple-system,'Segoe UI',sans-serif;line-height:1.6;color:#111827;background:#fff;-webkit-font-smoothing:antialiased}
h1{font-size:1.875rem;font-weight:700;line-height:1.2;margin:0 0 1rem}
h2{font-size:1.5rem;font-weight:600;line-height:1.3;margin:0 0 .75rem}
h3{font-size:1.25rem;font-weight:600;line-height:1.4;margin:0 0 .5rem}
p{margin:0 0 .75rem}
ul,ol{padding-left:1.5rem;margin:0 0 .75rem}
table{border-collapse:collapse;width:100%}
th,td{border:1px solid #e5e7eb;padding:6px 10px;text-align:left}
th{background:#f9fafb;font-weight:600}
img,video,canvas,svg{max-width:100%;height:auto}
a{color:#7c3aed;text-decoration:underline}
input,textarea,select{font:inherit;font-size:1rem;padding:8px 12px;border:1px solid #d1d5db;border-radius:6px;background:#fff;color:#111827;width:100%;display:block;margin:4px 0}
button{font:inherit;font-size:1rem;font-weight:500;padding:8px 16px;border:none;border-radius:6px;background:#7c3aed;color:#fff;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;min-height:40px;min-width:40px}
button:hover{opacity:.9}button:active{opacity:.8}
/* Layout */
.flex{display:flex}.inline-flex{display:inline-flex}.grid{display:grid}.block{display:block}.inline-block{display:inline-block}.hidden{display:none}
.flex-col{flex-direction:column}.flex-row{flex-direction:row}.flex-wrap{flex-wrap:wrap}.flex-1{flex:1 1 0%}.flex-none{flex:none}.flex-shrink-0{flex-shrink:0}
.items-start{align-items:flex-start}.items-center{align-items:center}.items-end{align-items:flex-end}.items-stretch{align-items:stretch}
.justify-start{justify-content:flex-start}.justify-center{justify-content:center}.justify-end{justify-content:flex-end}.justify-between{justify-content:space-between}.justify-around{justify-content:space-around}
.gap-1{gap:4px}.gap-2{gap:8px}.gap-3{gap:12px}.gap-4{gap:16px}.gap-5{gap:20px}.gap-6{gap:24px}.gap-8{gap:32px}
.grid-cols-2{grid-template-columns:repeat(2,1fr)}.grid-cols-3{grid-template-columns:repeat(3,1fr)}.grid-cols-4{grid-template-columns:repeat(4,1fr)}.grid-cols-5{grid-template-columns:repeat(5,1fr)}
.col-span-2{grid-column:span 2}.col-span-3{grid-column:span 3}.col-span-4{grid-column:span 4}
/* Sizing */
.w-full{width:100%}.w-auto{width:auto}.w-1\/2{width:50%}.w-1\/3{width:33.333%}.w-2\/3{width:66.667%}.w-1\/4{width:25%}
.h-full{height:100%}.h-auto{height:auto}.h-screen{height:100vh}.min-h-screen{min-height:100vh}
.max-w-sm{max-width:24rem}.max-w-md{max-width:28rem}.max-w-lg{max-width:32rem}.max-w-xl{max-width:36rem}.max-w-full{max-width:100%}
/* Padding */
.p-0{padding:0}.p-1{padding:4px}.p-2{padding:8px}.p-3{padding:12px}.p-4{padding:16px}.p-5{padding:20px}.p-6{padding:24px}.p-8{padding:32px}
.px-2{padding-left:8px;padding-right:8px}.px-3{padding-left:12px;padding-right:12px}.px-4{padding-left:16px;padding-right:16px}.px-6{padding-left:24px;padding-right:24px}
.py-1{padding-top:4px;padding-bottom:4px}.py-2{padding-top:8px;padding-bottom:8px}.py-3{padding-top:12px;padding-bottom:12px}.py-4{padding-top:16px;padding-bottom:16px}.py-6{padding-top:24px;padding-bottom:24px}
.pt-2{padding-top:8px}.pt-4{padding-top:16px}.pb-2{padding-bottom:8px}.pb-4{padding-bottom:16px}
/* Margin */
.m-0{margin:0}.m-2{margin:8px}.m-4{margin:16px}.mx-auto{margin-left:auto;margin-right:auto}
.mt-0{margin-top:0}.mt-1{margin-top:4px}.mt-2{margin-top:8px}.mt-3{margin-top:12px}.mt-4{margin-top:16px}.mt-6{margin-top:24px}.mt-8{margin-top:32px}
.mb-0{margin-bottom:0}.mb-1{margin-bottom:4px}.mb-2{margin-bottom:8px}.mb-3{margin-bottom:12px}.mb-4{margin-bottom:16px}.mb-6{margin-bottom:24px}.mb-8{margin-bottom:32px}
.ml-1{margin-left:4px}.ml-2{margin-left:8px}.ml-4{margin-left:16px}.mr-1{margin-right:4px}.mr-2{margin-right:8px}.mr-4{margin-right:16px}
/* Typography */
.text-xs{font-size:.75rem}.text-sm{font-size:.875rem}.text-base{font-size:1rem}.text-lg{font-size:1.125rem}.text-xl{font-size:1.25rem}.text-2xl{font-size:1.5rem}.text-3xl{font-size:1.875rem}.text-4xl{font-size:2.25rem}
.font-thin{font-weight:100}.font-light{font-weight:300}.font-normal{font-weight:400}.font-medium{font-weight:500}.font-semibold{font-weight:600}.font-bold{font-weight:700}.font-extrabold{font-weight:800}
.text-left{text-align:left}.text-center{text-align:center}.text-right{text-align:right}
.uppercase{text-transform:uppercase}.lowercase{text-transform:lowercase}.capitalize{text-transform:capitalize}
.truncate{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.leading-none{line-height:1}.leading-tight{line-height:1.25}.leading-normal{line-height:1.5}.leading-loose{line-height:2}
.tracking-wide{letter-spacing:.025em}.tracking-wider{letter-spacing:.05em}
/* Text colors */
.text-white{color:#fff!important}.text-black{color:#000!important}
.text-gray-50{color:#f9fafb}.text-gray-100{color:#f3f4f6}.text-gray-200{color:#e5e7eb}.text-gray-300{color:#d1d5db}.text-gray-400{color:#9ca3af}.text-gray-500{color:#6b7280}.text-gray-600{color:#4b5563}.text-gray-700{color:#374151}.text-gray-800{color:#1f2937}.text-gray-900{color:#111827}
.text-red-500{color:#ef4444}.text-red-600{color:#dc2626}.text-orange-400{color:#fb923c}.text-orange-500{color:#f97316}.text-yellow-400{color:#facc15}.text-yellow-500{color:#eab308}
.text-green-400{color:#4ade80}.text-green-500{color:#22c55e}.text-green-600{color:#16a34a}.text-blue-400{color:#60a5fa}.text-blue-500{color:#3b82f6}.text-blue-600{color:#2563eb}.text-blue-700{color:#1d4ed8}
.text-purple-400{color:#c084fc}.text-purple-500{color:#a855f7}.text-purple-600{color:#9333ea}.text-violet-600{color:#7c3aed}.text-indigo-600{color:#4f46e5}.text-pink-500{color:#ec4899}
/* Background colors */
.bg-transparent{background:transparent}.bg-white{background:#fff!important}.bg-black{background:#000!important}
.bg-gray-50{background:#f9fafb}.bg-gray-100{background:#f3f4f6}.bg-gray-200{background:#e5e7eb}.bg-gray-300{background:#d1d5db}.bg-gray-400{background:#9ca3af}.bg-gray-500{background:#6b7280}.bg-gray-600{background:#4b5563}.bg-gray-700{background:#374151}.bg-gray-800{background:#1f2937}.bg-gray-900{background:#111827}
.bg-slate-800{background:#1e293b}.bg-slate-900{background:#0f172a}
.bg-red-50{background:#fef2f2}.bg-red-100{background:#fee2e2}.bg-red-500{background:#ef4444}.bg-red-600{background:#dc2626}
.bg-orange-50{background:#fff7ed}.bg-orange-100{background:#ffedd5}.bg-orange-400{background:#fb923c}.bg-orange-500{background:#f97316}.bg-orange-600{background:#ea580c}
.bg-yellow-50{background:#fefce8}.bg-yellow-100{background:#fef9c3}.bg-yellow-400{background:#facc15}.bg-yellow-500{background:#eab308}
.bg-green-50{background:#f0fdf4}.bg-green-100{background:#dcfce7}.bg-green-500{background:#22c55e}.bg-green-600{background:#16a34a}
.bg-blue-50{background:#eff6ff}.bg-blue-100{background:#dbeafe}.bg-blue-500{background:#3b82f6}.bg-blue-600{background:#2563eb}.bg-blue-700{background:#1d4ed8}
.bg-purple-50{background:#faf5ff}.bg-purple-100{background:#f3e8ff}.bg-purple-500{background:#a855f7}.bg-purple-600{background:#9333ea}.bg-purple-700{background:#7e22ce}
.bg-violet-600{background:#7c3aed}.bg-violet-700{background:#6d28d9}.bg-indigo-600{background:#4f46e5}
.bg-pink-500{background:#ec4899}.bg-pink-600{background:#db2777}
/* Border */
.border{border:1px solid #e5e7eb}.border-0{border:0}.border-2{border:2px solid #e5e7eb}
.border-t{border-top:1px solid #e5e7eb}.border-b{border-bottom:1px solid #e5e7eb}.border-l{border-left:1px solid #e5e7eb}.border-r{border-right:1px solid #e5e7eb}
.border-gray-200{border-color:#e5e7eb}.border-gray-300{border-color:#d1d5db}.border-gray-600{border-color:#4b5563}.border-transparent{border-color:transparent}
.rounded-none{border-radius:0}.rounded-sm{border-radius:2px}.rounded{border-radius:4px}.rounded-md{border-radius:6px}.rounded-lg{border-radius:8px}.rounded-xl{border-radius:12px}.rounded-2xl{border-radius:16px}.rounded-full{border-radius:9999px}
/* Shadow */
.shadow-sm{box-shadow:0 1px 2px rgba(0,0,0,.05)}.shadow{box-shadow:0 1px 3px rgba(0,0,0,.1)}.shadow-md{box-shadow:0 4px 6px rgba(0,0,0,.07)}.shadow-lg{box-shadow:0 10px 15px rgba(0,0,0,.1)}
/* Misc */
.overflow-hidden{overflow:hidden}.overflow-auto{overflow:auto}.overflow-x-auto{overflow-x:auto}.overflow-y-auto{overflow-y:auto}
.relative{position:relative}.absolute{position:absolute}.fixed{position:fixed}.sticky{position:sticky}
.inset-0{inset:0}.top-0{top:0}.bottom-0{bottom:0}.left-0{left:0}.right-0{right:0}
.cursor-pointer{cursor:pointer}.select-none{user-select:none}
.opacity-0{opacity:0}.opacity-50{opacity:.5}.opacity-75{opacity:.75}.opacity-100{opacity:1}
.transition{transition:all 150ms ease}.duration-200{transition-duration:200ms}.duration-300{transition-duration:300ms}
.z-10{z-index:10}.z-20{z-index:20}.z-50{z-index:50}
.space-y-1>*+*{margin-top:4px}.space-y-2>*+*{margin-top:8px}.space-y-3>*+*{margin-top:12px}.space-y-4>*+*{margin-top:16px}
.space-x-1>*+*{margin-left:4px}.space-x-2>*+*{margin-left:8px}.space-x-4>*+*{margin-left:16px}
.divide-y>*+*{border-top:1px solid #e5e7eb}
.aspect-square{aspect-ratio:1/1}
.sr-only{position:absolute;width:1px;height:1px;padding:0;margin:-1px;overflow:hidden;clip:rect(0,0,0,0);border:0}
"""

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
