package com.privateai.gallery.tools

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

private const val FILES_DIR_NAME = "agent_files"
private const val MAX_READ_CHARS = 8_000

fun fileReadTool(context: Context): Tool = Tool(
    name = "file_read",
    description = "Reads a text file from Knit's private storage. " +
        "Args: filename (e.g. 'notes.txt'). Only files in Knit's storage can be read.",
    example = """{"tool":"file_read","args":{"filename":"notes.txt"}}""",
    execute = { args ->
        val filename = sanitizeFilename(args["filename"]?.jsonPrimitive?.contentOrNull)
            ?: throw IllegalArgumentException("missing or invalid 'filename'")
        val file = File(getFilesDir(context), filename)
        if (!file.exists()) {
            return@Tool buildJsonObject { put("error", JsonPrimitive("file not found: $filename")) }
        }
        val content = file.readText()
        val truncated = content.length > MAX_READ_CHARS
        buildJsonObject {
            put("filename", JsonPrimitive(filename))
            put("content", JsonPrimitive(content.take(MAX_READ_CHARS)))
            put("size_bytes", JsonPrimitive(file.length()))
            if (truncated) put("truncated", JsonPrimitive(true))
        }
    },
)

fun fileWriteTool(context: Context): Tool = Tool(
    name = "file_write",
    description = "Writes or appends text to a file in Knit's private storage. " +
        "Args: filename (e.g. 'notes.txt'), content (text to write), append (optional bool, default false).",
    example = """{"tool":"file_write","args":{"filename":"notes.txt","content":"Meeting notes..."}}""",
    execute = { args ->
        val filename = sanitizeFilename(args["filename"]?.jsonPrimitive?.contentOrNull)
            ?: throw IllegalArgumentException("missing or invalid 'filename'")
        val content = args["content"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'content'")
        val append = args["append"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        val file = File(getFilesDir(context), filename)
        if (append) file.appendText(content) else file.writeText(content)
        buildJsonObject {
            put("written", JsonPrimitive(true))
            put("filename", JsonPrimitive(filename))
            put("bytes_written", JsonPrimitive(content.length))
            put("mode", JsonPrimitive(if (append) "append" else "overwrite"))
        }
    },
)

fun fileListTool(context: Context): Tool = Tool(
    name = "file_list",
    description = "Lists files in Knit's private storage.",
    example = """{"tool":"file_list","args":{}}""",
    execute = { _ ->
        val dir = getFilesDir(context)
        val files = dir.listFiles()?.sortedBy { it.name } ?: emptyList()
        buildJsonObject {
            put("count", JsonPrimitive(files.size))
            put(
                "files",
                buildJsonArray {
                    files.forEach { f ->
                        add(buildJsonObject {
                            put("name", JsonPrimitive(f.name))
                            put("size_bytes", JsonPrimitive(f.length()))
                            put("modified", JsonPrimitive(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(f.lastModified()))))
                        })
                    }
                },
            )
        }
    },
)

fun fileEditTool(context: Context): Tool = Tool(
    name = "file_edit",
    description = "Replaces all occurrences of a string in a file (like sed). " +
        "Args: filename, old_text (exact string to find), new_text (replacement).",
    example = """{"tool":"file_edit","args":{"filename":"notes.txt","old_text":"TODO","new_text":"DONE"}}""",
    execute = { args ->
        val filename = sanitizeFilename(args["filename"]?.jsonPrimitive?.contentOrNull)
            ?: throw IllegalArgumentException("missing or invalid 'filename'")
        val oldText = args["old_text"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'old_text'")
        val newText = args["new_text"]?.jsonPrimitive?.contentOrNull ?: ""
        val file = File(getFilesDir(context), filename)
        if (!file.exists()) return@Tool buildJsonObject { put("error", JsonPrimitive("file not found: $filename")) }
        val original = file.readText()
        val count = original.split(oldText).size - 1
        if (count == 0) return@Tool buildJsonObject {
            put("found", JsonPrimitive(false))
            put("message", JsonPrimitive("'$oldText' not found in file"))
        }
        file.writeText(original.replace(oldText, newText))
        buildJsonObject {
            put("replaced", JsonPrimitive(count))
            put("filename", JsonPrimitive(filename))
        }
    },
)

fun fileSearchTool(context: Context): Tool = Tool(
    name = "file_search",
    description = "Searches files in Knit's private storage by name or content. " +
        "Args: query (text to find), search_in ('name', 'content', or 'both', default 'both').",
    example = """{"tool":"file_search","args":{"query":"meeting"}}""",
    execute = { args ->
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val searchIn = args["search_in"]?.jsonPrimitive?.contentOrNull ?: "both"
        val dir = getFilesDir(context)
        val files: List<java.io.File> = dir.listFiles()?.toList() ?: emptyList()
        val matches = mutableListOf<kotlinx.serialization.json.JsonObject>()
        files.forEach { f: java.io.File ->
            val nameMatch = searchIn != "content" && f.name.contains(query, ignoreCase = true)
            val contentSnippet = if (searchIn != "name" && f.length() < 500_000L) {
                val text = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: ""
                val idx = text.indexOf(query, ignoreCase = true)
                if (idx >= 0) text.substring(maxOf(0, idx - 40), minOf(text.length, idx + 100)).trim() else null
            } else null
            if (nameMatch || contentSnippet != null) {
                matches += buildJsonObject {
                    put("filename", JsonPrimitive(f.name))
                    if (nameMatch) put("name_match", JsonPrimitive(true))
                    if (contentSnippet != null) put("snippet", JsonPrimitive("…$contentSnippet…"))
                }
            }
        }
        buildJsonObject {
            put("query", JsonPrimitive(query))
            put("count", JsonPrimitive(matches.size))
            put("matches", buildJsonArray { matches.forEach { add(it) } })
        }
    },
)

fun fileDownloadTool(context: Context): Tool = Tool(
    name = "file_download",
    description = "Downloads a URL to a file in Knit's private storage. " +
        "Args: url (required), filename (optional, default = last URL segment).",
    example = """{"tool":"file_download","args":{"url":"https://example.com/data.txt","filename":"data.txt"}}""",
    execute = { args ->
        val url = args["url"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'url'")
        val defaultName = url.substringAfterLast('/').substringBefore('?').ifBlank { "download" }
        val filename = sanitizeFilename(args["filename"]?.jsonPrimitive?.contentOrNull ?: defaultName)
            ?: "download"
        withContext(Dispatchers.IO) {
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000
                instanceFollowRedirects = true
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) return@withContext buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
                val file = File(getFilesDir(context), filename)
                conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                buildJsonObject {
                    put("saved", JsonPrimitive(true))
                    put("filename", JsonPrimitive(filename))
                    put("size_bytes", JsonPrimitive(file.length()))
                }
            } catch (e: Exception) {
                buildJsonObject { put("error", JsonPrimitive(e.message ?: "download failed")) }
            } finally {
                conn.disconnect()
            }
        }
    },
)

fun fileDeleteTool(context: Context): Tool = Tool(
    name = "file_delete",
    description = "Deletes a file from Knit's private storage. " +
        "Args: filename (e.g. 'notes.txt').",
    example = """{"tool":"file_delete","args":{"filename":"notes.txt"}}""",
    execute = { args ->
        val filename = sanitizeFilename(args["filename"]?.jsonPrimitive?.contentOrNull)
            ?: throw IllegalArgumentException("missing or invalid 'filename'")
        val file = File(getFilesDir(context), filename)
        val existed = file.exists()
        if (existed) file.delete()
        buildJsonObject {
            put("deleted", JsonPrimitive(existed))
            put("filename", JsonPrimitive(filename))
        }
    },
)

private fun getFilesDir(context: Context): File =
    File(context.filesDir, FILES_DIR_NAME).also { it.mkdirs() }

private fun sanitizeFilename(name: String?): String? {
    if (name.isNullOrBlank()) return null
    // Strip path traversal and only allow safe characters
    val safe = name.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim()
    return safe.ifBlank { null }
}
