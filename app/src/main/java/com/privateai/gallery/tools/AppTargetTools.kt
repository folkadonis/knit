package com.privateai.gallery.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Tools that reach OTHER installed Android apps — the honest mechanism for
 * cross-app actions (Intents), since Android apps don't expose MCP servers.
 *
 * Everything here either launches an app the user already has or opens a
 * deep link; the target app shows its own UI, so the user always confirms the
 * actual action. No restricted permissions — only Android 11+ package
 * visibility via the <queries> block in AndroidManifest.xml, which must stay in
 * sync with [KNOWN_APP_PACKAGES].
 */

/** Friendly name → package id for popular apps. Keep in sync with <queries>. */
val KNOWN_APP_PACKAGES: Map<String, String> = mapOf(
    "whatsapp" to "com.whatsapp",
    "telegram" to "org.telegram.messenger",
    "signal" to "org.thoughtcrime.securesms",
    "instagram" to "com.instagram.android",
    "messenger" to "com.facebook.orca",
    "facebook" to "com.facebook.katana",
    "youtube" to "com.google.android.youtube",
    "spotify" to "com.spotify.music",
    "gmail" to "com.google.android.gm",
    "chrome" to "com.android.chrome",
    "maps" to "com.google.android.apps.maps",
    "x" to "com.twitter.android",
    "twitter" to "com.twitter.android",
    "linkedin" to "com.linkedin.android",
    "slack" to "com.Slack",
    "discord" to "com.discord",
    "reddit" to "com.reddit.frontpage",
    "netflix" to "com.netflix.mediaclient",
)

/** Resolves a user/agent-supplied app name to a package id: a known friendly
 *  name, or a literal package id (contains a dot). Null when unrecognised. */
fun resolveAppPackage(name: String): String? {
    val key = name.trim().lowercase()
    return KNOWN_APP_PACKAGES[key] ?: key.takeIf { it.contains('.') && it.none { c -> c.isWhitespace() } }
}

/** Builds a wa.me URL that opens a WhatsApp chat (optionally to [number], with
 *  pre-filled [text]). Non-digits are stripped from the number. Pure JVM
 *  (URLEncoder, not android.net.Uri) so it's unit-testable; spaces as %20. */
fun whatsAppUrl(number: String, text: String): String {
    val digits = number.filter { it.isDigit() }
    val q = if (text.isBlank()) "" else
        "?text=" + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    return if (digits.isEmpty()) "https://wa.me/$q" else "https://wa.me/$digits$q"
}

fun appOpenTool(context: Context): Tool = Tool(
    name = "app.open",
    description = "Opens another installed app by name (whatsapp, telegram, instagram, youtube, " +
        "spotify, gmail, maps, chrome…) or a package id. Returns an error if the app isn't installed.",
    example = """{"tool":"app.open","args":{"app":"whatsapp"}}""",
    schema = ToolSchema(listOf(ArgSpec("app", ArgType.STRING, required = true))),
    execute = { args ->
        val name = args["app"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'app'")
        val pkg = resolveAppPackage(name)
        val launch = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
        when {
            pkg == null -> buildJsonObject {
                put("error", JsonPrimitive("unknown app: $name. Use a name like whatsapp, telegram, instagram, or a package id."))
            }
            launch == null -> buildJsonObject {
                put("error", JsonPrimitive("$name is not installed on this phone."))
            }
            else -> {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                buildJsonObject {
                    put("launched", JsonPrimitive(true))
                    put("package", JsonPrimitive(pkg))
                }
            }
        }
    },
)

fun appListTool(context: Context): Tool = Tool(
    name = "app.list",
    description = "Lists which popular apps are installed on this phone (whatsapp, telegram, instagram, " +
        "etc.) so you can pick one to open or share to. No args.",
    example = """{"tool":"app.list","args":{}}""",
    execute = {
        val pm = context.packageManager
        val installed = KNOWN_APP_PACKAGES.entries
            .distinctBy { it.value }
            .filter { runCatching { pm.getLaunchIntentForPackage(it.value) != null }.getOrDefault(false) }
            .map { it.key }
        buildJsonObject { put("installed", JsonArray(installed.map { JsonPrimitive(it) })) }
    },
)

fun appDeepLinkTool(context: Context): Tool = Tool(
    name = "app.deep_link",
    description = "Opens a URI in whatever app handles it — https links, geo:, tel:, or app schemes " +
        "like whatsapp://, tg://, spotify:. The handling app opens for the user. Args: uri.",
    example = """{"tool":"app.deep_link","args":{"uri":"https://wa.me/14155552671?text=Hi"}}""",
    schema = ToolSchema(listOf(ArgSpec("uri", ArgType.STRING, required = true))),
    execute = { args ->
        val uriStr = args["uri"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'uri'")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
            buildJsonObject {
                put("launched", JsonPrimitive(true))
                put("uri", JsonPrimitive(uriStr))
            }
        } catch (e: ActivityNotFoundException) {
            buildJsonObject { put("error", JsonPrimitive("no app on this phone can open: $uriStr")) }
        }
    },
)

fun whatsAppSendTool(context: Context): Tool = Tool(
    name = "whatsapp.send",
    description = "Opens WhatsApp to send a message — optionally to a phone number (international " +
        "format, country code, no +) with pre-filled text. The user taps Send in WhatsApp. " +
        "Args: text (optional), number (optional).",
    example = """{"tool":"whatsapp.send","args":{"number":"14155552671","text":"Running 10 min late"}}""",
    schema = ToolSchema(listOf(
        ArgSpec("text", ArgType.STRING),
        ArgSpec("number", ArgType.STRING),
    )),
    execute = { args ->
        val text = args["text"]?.jsonPrimitive?.contentOrNull ?: ""
        val number = args["number"]?.jsonPrimitive?.contentOrNull ?: ""
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(whatsAppUrl(number, text))).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
            buildJsonObject {
                put("launched", JsonPrimitive(true))
                if (number.isNotBlank()) put("number", JsonPrimitive(number.filter { it.isDigit() }))
            }
        } catch (e: ActivityNotFoundException) {
            buildJsonObject { put("error", JsonPrimitive("WhatsApp isn't available to handle this.")) }
        }
    },
)
