package com.privateai.gallery.tools

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.OutputStream

/**
 * "Claude-style" file generation tools — the agent writes a file the user
 * can immediately find in their phone's Downloads folder.
 *
 * Output location:
 *  - Android 10+ (API 29+): public Downloads/Knit/ via MediaStore. No
 *    permission needed, file survives app uninstall, any file manager opens
 *    it directly.
 *  - Older: app-private external Downloads dir
 *    (getExternalFilesDir(DIRECTORY_DOWNLOADS)). Still visible to the user
 *    in the file manager under Android/data/com.privateai.gallery/files/,
 *    but cleared on uninstall.
 *
 * Filenames are sanitized — agent can't write a path-traversal like
 * "../../../tmp/x" or land outside the Knit subfolder.
 */
private const val KNIT_DOWNLOAD_SUBDIR = "Knit"

fun fileSaveTextTool(context: Context): Tool = Tool(
    name = "file.save_text",
    description = "Saves a text file to the user's Downloads folder so they can open / share it from their file manager. " +
        "Args: filename (e.g. \"meeting-notes.txt\" — extension auto-appended if missing), content (the full text). " +
        "Returns: {saved, path, size_bytes}.",
    example = """{"tool":"file.save_text","args":{"filename":"meeting-notes.txt","content":"# Meeting notes\n\n- Topic A\n- Topic B"}}""",
    execute = { args ->
        val rawName = args["filename"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'filename'")
        val content = args["content"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'content'")
        val safeName = sanitizeUserFilename(rawName, defaultExt = "txt")
        val bytes = content.toByteArray(Charsets.UTF_8)
        val (path, displayPath) = withContext(Dispatchers.IO) {
            writeToDownloads(context, safeName, "text/plain") { it.write(bytes) }
        }
        buildJsonObject {
            put("saved", JsonPrimitive(true))
            put("filename", JsonPrimitive(safeName))
            put("path", JsonPrimitive(displayPath))
            put("size_bytes", JsonPrimitive(bytes.size))
        }
    },
)

fun fileSavePdfTool(context: Context): Tool = Tool(
    name = "file.save_pdf",
    description = "Generates a PDF from a title + body and saves it to Downloads. " +
        "Args: filename (e.g. \"report.pdf\"), title (shown bold on page 1), body (plain text — line breaks preserved, " +
        "long lines wrap, content paginates automatically). " +
        "Returns: {saved, path, page_count, size_bytes}.",
    example = """{"tool":"file.save_pdf","args":{"filename":"report.pdf","title":"Quarterly summary","body":"Sales rose 12% QoQ ..."}}""",
    execute = { args ->
        val rawName = args["filename"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'filename'")
        val title = args["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val body = args["body"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'body'")
        val safeName = sanitizeUserFilename(rawName, defaultExt = "pdf")
        val (pageCount, sizeBytes, displayPath) = withContext(Dispatchers.IO) {
            val (path, dp) = writeToDownloads(context, safeName, "application/pdf") { out ->
                renderPdfTo(out, title, body)
            }
            val len = File(path).length().takeIf { it > 0 } ?: 0L
            // page count comes back as a global — captured below
            Triple(lastPdfPageCount, len, dp)
        }
        buildJsonObject {
            put("saved", JsonPrimitive(true))
            put("filename", JsonPrimitive(safeName))
            put("path", JsonPrimitive(displayPath))
            put("page_count", JsonPrimitive(pageCount))
            put("size_bytes", JsonPrimitive(sizeBytes))
        }
    },
)

// ─────────────────────────── internals ───────────────────────────

/** Captured during renderPdfTo; read by fileSavePdfTool. Single-threaded
 *  (Dispatchers.IO) but the tools serialise within one chat turn anyway, so
 *  a shared var is safe here. */
@Volatile private var lastPdfPageCount: Int = 0

/**
 * Cleans up a user-supplied filename. Strips path separators, hidden-dot
 * prefixes, control chars, and ensures the extension is sane. Returns the
 * filename only — never a path.
 */
private fun sanitizeUserFilename(raw: String, defaultExt: String): String {
    val base = raw.trim()
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("[\\x00-\\x1F\\x7F]"), "")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trimStart('.')
        .ifBlank { "file" }
    val truncated = if (base.length > 80) base.substring(0, 80) else base
    return if (truncated.contains('.')) truncated
    else "$truncated.$defaultExt"
}

/**
 * Writes a file to public Downloads/Knit/ on Android 10+, or the app-private
 * external Downloads dir on older. Returns the absolute filesystem path and
 * a user-friendly display path.
 */
private fun writeToDownloads(
    context: Context,
    filename: String,
    mimeType: String,
    write: (OutputStream) -> Unit,
): Pair<String, String> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val cv = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, filename)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + KNIT_DOWNLOAD_SUBDIR,
            )
        }
        val resolver = context.contentResolver
        val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            ?: throw IllegalStateException("MediaStore.insert returned null")
        try {
            resolver.openOutputStream(uri)?.use(write)
                ?: throw IllegalStateException("openOutputStream returned null")
            // Best-effort resolve the filesystem path for the JSON result (some
            // ROMs hide it; fall back to the URI string).
            val displayPath = "Downloads/$KNIT_DOWNLOAD_SUBDIR/$filename"
            return uri.toString() to displayPath
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
    // Pre-Q fallback: app-private external Downloads (no permission needed,
    // visible at Android/data/<pkg>/files/Download/Knit/<file>).
    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), KNIT_DOWNLOAD_SUBDIR)
    if (!dir.exists()) dir.mkdirs()
    val file = File(dir, filename)
    file.outputStream().use(write)
    val displayPath = "Android/data/${context.packageName}/files/Download/$KNIT_DOWNLOAD_SUBDIR/$filename"
    return file.absolutePath to displayPath
}

/**
 * Renders a simple text PDF on A4 pages (595 × 842 pt). Title in bold on
 * page 1, then the body wrapped to the printable width with 50pt margins.
 * Paginates automatically when the cursor passes the bottom margin.
 */
private fun renderPdfTo(out: OutputStream, title: String, body: String) {
    val pageWidth = 595
    val pageHeight = 842
    val marginX = 50f
    val marginY = 60f
    val printableWidth = pageWidth - 2 * marginX
    val lineHeight = 16f
    val titleSize = 18f
    val bodySize = 11f

    val titlePaint = Paint().apply {
        color = Color.BLACK
        textSize = titleSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
    }
    val bodyPaint = Paint().apply {
        color = Color.BLACK
        textSize = bodySize
        typeface = Typeface.SANS_SERIF
        isAntiAlias = true
    }

    val pdf = PdfDocument()
    var pageNum = 1
    var pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
    var page = pdf.startPage(pageInfo)
    var canvas = page.canvas
    var y = marginY

    if (title.isNotBlank()) {
        canvas.drawText(title, marginX, y + titleSize, titlePaint)
        y += titleSize + 14f
    }

    fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val words = text.split(' ')
        val lines = mutableListOf<String>()
        val current = StringBuilder()
        for (w in words) {
            val tentative = if (current.isEmpty()) w else "$current $w"
            if (paint.measureText(tentative) <= maxWidth) {
                current.clear()
                current.append(tentative)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                if (paint.measureText(w) > maxWidth) {
                    // Word longer than line — hard-break by chars.
                    var rem = w
                    while (paint.measureText(rem) > maxWidth) {
                        var lo = 1; var hi = rem.length
                        while (lo < hi) {
                            val mid = (lo + hi + 1) / 2
                            if (paint.measureText(rem.substring(0, mid)) <= maxWidth) lo = mid else hi = mid - 1
                        }
                        lines.add(rem.substring(0, lo))
                        rem = rem.substring(lo)
                    }
                    current.clear()
                    if (rem.isNotEmpty()) current.append(rem)
                } else {
                    current.clear()
                    current.append(w)
                }
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    for (rawLine in body.lines()) {
        val lines = if (rawLine.isBlank()) listOf("") else wrap(rawLine, bodyPaint, printableWidth)
        for (line in lines) {
            if (y + lineHeight > pageHeight - marginY) {
                pdf.finishPage(page)
                pageNum++
                pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
                page = pdf.startPage(pageInfo)
                canvas = page.canvas
                y = marginY
            }
            canvas.drawText(line, marginX, y + bodySize, bodyPaint)
            y += lineHeight
        }
    }
    pdf.finishPage(page)
    lastPdfPageCount = pageNum
    pdf.writeTo(out)
    pdf.close()
}
