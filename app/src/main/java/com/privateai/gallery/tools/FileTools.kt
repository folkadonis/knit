package com.privateai.gallery.tools

import android.content.Context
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
