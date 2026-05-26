package com.privateai.gallery.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

fun phoneCallTool(context: Context): Tool = Tool(
    name = "phone_call",
    description = "Opens the dialer with a phone number pre-filled. User still taps 'Call'. No permission needed. " +
        "Args: number (phone number string, e.g. '+14155552671').",
    example = """{"tool":"phone_call","args":{"number":"+14155552671"}}""",
    execute = { args ->
        val number = args["number"]?.jsonPrimitive()
            ?: throw IllegalArgumentException("missing 'number'")
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("number", JsonPrimitive(number))
        }
    },
)

fun openUrlTool(context: Context): Tool = Tool(
    name = "open_url",
    description = "Opens a URL in the default browser or app. " +
        "Args: url (full URL including scheme, e.g. 'https://example.com').",
    example = """{"tool":"open_url","args":{"url":"https://example.com"}}""",
    execute = { args ->
        val url = args["url"]?.jsonPrimitive()
            ?: throw IllegalArgumentException("missing 'url'")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("url", JsonPrimitive(url))
        }
    },
)

private fun kotlinx.serialization.json.JsonElement.jsonPrimitive() =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.content
