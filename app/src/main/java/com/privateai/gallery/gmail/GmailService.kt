package com.privateai.gallery.gmail

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin client for the Gmail REST API. Direct HTTPS — no Google API client
 * library — to keep the APK small and avoid version-conflict pain.
 *
 * Every method authenticates via [GmailAuth.getValidAccessToken]. A 401 on
 * the first try clears the cached access token and retries once; that handles
 * the rare case where Google revokes a token before its declared expiry.
 *
 * All public methods run on Dispatchers.IO and may throw IOException /
 * GmailApiException — the tool layer maps those to JSON error objects so the
 * model can read them.
 */
@Singleton
class GmailService @Inject constructor(
    private val auth: GmailAuth,
) {
    class GmailApiException(val code: Int, message: String) : RuntimeException(message)

    /** Summary of one message in the inbox. */
    data class MessageSummary(
        val id: String,
        val threadId: String,
        val from: String,
        val subject: String,
        val snippet: String,
        val date: String,
        val unread: Boolean,
        val labelIds: List<String>,
    )

    /** Full message body for triage. */
    data class MessageFull(
        val id: String,
        val threadId: String,
        val from: String,
        val to: String,
        val subject: String,
        val date: String,
        val body: String,
        val messageIdHeader: String?,
        val labelIds: List<String>,
    )

    suspend fun listMessages(query: String, maxResults: Int = 20): List<MessageSummary> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val ids = parseMessageIds(get("${GmailConfig.GMAIL_API_BASE}/messages?q=$q&maxResults=$maxResults"))
        ids.map { fetchSummary(it.first, it.second) }
    }

    suspend fun getMessage(id: String): MessageFull = withContext(Dispatchers.IO) {
        val raw = get("${GmailConfig.GMAIL_API_BASE}/messages/$id?format=full")
        val obj = JSONObject(raw)
        val payload = obj.optJSONObject("payload") ?: JSONObject()
        val headers = headerMap(payload.optJSONArray("headers"))
        MessageFull(
            id = obj.optString("id"),
            threadId = obj.optString("threadId"),
            from = headers["from"] ?: "",
            to = headers["to"] ?: "",
            subject = headers["subject"] ?: "(no subject)",
            date = headers["date"] ?: "",
            body = extractBody(payload),
            messageIdHeader = headers["message-id"],
            labelIds = obj.optJSONArray("labelIds")?.toStringList() ?: emptyList(),
        )
    }

    suspend fun modifyLabels(
        messageId: String,
        addLabelIds: List<String>,
        removeLabelIds: List<String>,
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("addLabelIds", JSONArray(addLabelIds))
            put("removeLabelIds", JSONArray(removeLabelIds))
        }
        post("${GmailConfig.GMAIL_API_BASE}/messages/$messageId/modify", body.toString())
    }

    /** Returns the labelId for `name`, creating it if missing. Caches across
     *  calls within the singleton. */
    suspend fun getOrCreateLabel(name: String): String = withContext(Dispatchers.IO) {
        labelCache[name]?.let { return@withContext it }
        val list = JSONObject(get("${GmailConfig.GMAIL_API_BASE}/labels"))
        val existing = list.optJSONArray("labels")?.toJsonObjectList()
            ?.firstOrNull { it.optString("name").equals(name, ignoreCase = true) }
        val id = existing?.optString("id") ?: run {
            val body = JSONObject().apply {
                put("name", name)
                put("labelListVisibility", "labelShow")
                put("messageListVisibility", "show")
            }
            val resp = JSONObject(post("${GmailConfig.GMAIL_API_BASE}/labels", body.toString()))
            resp.optString("id")
        }
        labelCache[name] = id
        id
    }

    /** Creates a draft (saved in Drafts). Returns the draft id. */
    suspend fun createDraft(
        to: String,
        subject: String,
        body: String,
        threadId: String? = null,
        inReplyTo: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val raw = buildString {
            append("To: ").append(to).append("\r\n")
            append("Subject: ").append(subject).append("\r\n")
            if (inReplyTo != null) {
                append("In-Reply-To: ").append(inReplyTo).append("\r\n")
                append("References: ").append(inReplyTo).append("\r\n")
            }
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("\r\n")
            append(body)
        }
        val encoded = Base64.encodeToString(
            raw.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        val payload = JSONObject().apply {
            val msg = JSONObject().apply {
                put("raw", encoded)
                if (threadId != null) put("threadId", threadId)
            }
            put("message", msg)
        }
        val resp = JSONObject(post("${GmailConfig.GMAIL_API_BASE}/drafts", payload.toString()))
        resp.optString("id")
    }

    /** Sends a previously created draft. Returns the resulting messageId. */
    suspend fun sendDraft(draftId: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("id", draftId).toString()
        val resp = JSONObject(post("${GmailConfig.GMAIL_API_BASE}/drafts/send", body))
        // Send response is a Message, not a Draft, so .id is the messageId.
        resp.optString("id")
    }

    // ---- internals ----

    private val labelCache = mutableMapOf<String, String>()

    private fun parseMessageIds(raw: String): List<Pair<String, String>> {
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("messages") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            o.optString("id") to o.optString("threadId")
        }
    }

    private suspend fun fetchSummary(id: String, threadId: String): MessageSummary = withContext(Dispatchers.IO) {
        val raw = get(
            "${GmailConfig.GMAIL_API_BASE}/messages/$id?format=metadata" +
                "&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date"
        )
        val obj = JSONObject(raw)
        val headers = headerMap(obj.optJSONObject("payload")?.optJSONArray("headers"))
        val labels = obj.optJSONArray("labelIds")?.toStringList() ?: emptyList()
        MessageSummary(
            id = id,
            threadId = threadId,
            from = headers["from"] ?: "",
            subject = headers["subject"] ?: "(no subject)",
            snippet = stripHtml(obj.optString("snippet")),
            date = headers["date"] ?: "",
            unread = "UNREAD" in labels,
            labelIds = labels,
        )
    }

    private fun headerMap(headers: JSONArray?): Map<String, String> {
        if (headers == null) return emptyMap()
        val out = mutableMapOf<String, String>()
        for (i in 0 until headers.length()) {
            val h = headers.getJSONObject(i)
            out[h.optString("name").lowercase()] = h.optString("value")
        }
        return out
    }

    private fun extractBody(payload: JSONObject): String {
        // Walk MIME parts depth-first, preferring text/plain. Falls back to
        // text/html with tags stripped if no plaintext part exists.
        val plain = findPart(payload, "text/plain")
        if (plain != null) return decode(plain)
        val html = findPart(payload, "text/html")
        if (html != null) return stripHtml(decode(html))
        // Single-part message: body sits directly on the payload.
        return decode(payload)
    }

    private fun findPart(node: JSONObject, mimeType: String): JSONObject? {
        if (node.optString("mimeType") == mimeType && node.optJSONObject("body") != null) return node
        val parts = node.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val sub = parts.getJSONObject(i)
            findPart(sub, mimeType)?.let { return it }
        }
        return null
    }

    private fun decode(part: JSONObject): String {
        val body = part.optJSONObject("body") ?: return ""
        val data = body.optString("data").takeIf { it.isNotEmpty() } ?: return ""
        return try {
            String(Base64.decode(data, Base64.URL_SAFE), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun stripHtml(html: String): String =
        html.replace(Regex("<style.*?</style>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<script.*?</script>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<[^>]+>"), " ")
            .let { decodeEntities(it) }
            .replace(Regex("[\\s\\u00A0]+"), " ")
            .trim()

    /** Decodes the HTML entities Gmail leaves in snippets/bodies (&amp; &#39; &lt; …)
     *  so they never surface as literal "&amp;"/"&#39;" in a summary. */
    private fun decodeEntities(s: String): String {
        var t = Regex("&#(\\d{1,6});").replace(s) { m ->
            m.groupValues[1].toIntOrNull()?.let { Character.toChars(it).concatToString() } ?: m.value
        }
        t = Regex("&#x([0-9a-fA-F]{1,6});").replace(t) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { Character.toChars(it).concatToString() } ?: m.value
        }
        return t.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }

    private fun JSONArray.toStringList(): List<String> = (0 until length()).map { getString(it) }
    private fun JSONArray.toJsonObjectList(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    // --- HTTP helpers ---

    private suspend fun get(url: String): String = call(url, "GET", null)
    private suspend fun post(url: String, body: String): String = call(url, "POST", body)

    private suspend fun call(url: String, method: String, body: String?): String {
        var attempt = 0
        while (true) {
            val token = auth.getValidAccessToken()
                ?: throw GmailApiException(401, "Not signed in to Gmail. Connect Gmail in Settings.")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }
            try {
                if (body != null) {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
                }
                val code = conn.responseCode
                if (code == 401 && attempt == 0) {
                    // Cached access token rejected — force a refresh and retry once.
                    Log.i(TAG, "401, forcing refresh and retrying")
                    auth.signOutAccessTokenOnly()
                    attempt++
                    continue
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
                if (code !in 200..299) {
                    throw GmailApiException(code, "Gmail $code: ${text.take(400)}")
                }
                return text
            } finally {
                conn.disconnect()
            }
        }
    }

    private companion object {
        const val TAG = "GmailService"
    }
}
