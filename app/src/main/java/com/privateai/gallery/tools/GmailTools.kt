package com.privateai.gallery.tools

import com.privateai.gallery.gmail.GmailService
import com.privateai.gallery.gmail.SendConsentGate
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** "Priority/High" gets created on first use and reused. */
private const val PRIORITY_HIGH_LABEL = "Priority/High"
private const val PRIORITY_LOW_LABEL = "Priority/Low"

/** Pulls the bare address out of a "Display Name <addr@host>" From/To header. */
private fun bareEmail(raw: String): String {
    val angle = Regex("<([^>]+)>").find(raw)?.groupValues?.get(1)
    return (angle ?: raw).trim()
}

fun gmailListUnreadTool(gmail: GmailService): Tool = Tool(
    name = "gmail.list_unread",
    description = "Lists the user's unread Gmail messages. " +
        "Optional args: max (default 10, max 25), query (extra Gmail search filter like 'from:boss' or 'newer_than:1d'). " +
        "Returns: {count, messages:[{id,from,email,subject,snippet}]}. " +
        "'email' is the sender's bare address — pass it straight to gmail.create_draft 'to'.",
    example = """{"tool":"gmail.list_unread","args":{"max":10}}""",
    schema = ToolSchema(listOf(
        ArgSpec("max", ArgType.INT, description = "1-25, default 10"),
        ArgSpec("query", ArgType.STRING, description = "extra Gmail search filter"),
    )),
    execute = { args ->
        val max = (args["max"]?.jsonPrimitive?.intOrNull ?: 10).coerceIn(1, 25)
        val extra = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val query = if (extra.isNotEmpty()) "is:unread $extra" else "is:unread"
        val list = gmail.listMessages(query, max)
        buildJsonObject {
            put("count", JsonPrimitive(list.size))
            // Keep each row lean: drop the date and labelIds (not needed for triage)
            // and cap the snippet so a 10-message inbox stays small in context.
            put("messages", buildJsonArray {
                list.forEach { m ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(m.id))
                        put("from", JsonPrimitive(m.from))
                        put("email", JsonPrimitive(bareEmail(m.from)))
                        put("subject", JsonPrimitive(m.subject))
                        put("snippet", JsonPrimitive(m.snippet.take(140)))
                    })
                }
            })
        }
    },
)

fun gmailGetTool(gmail: GmailService): Tool = Tool(
    name = "gmail.get",
    description = "Fetches the full body of one Gmail message by id (id is obtained from gmail.list_unread). " +
        "Returns: {id, from, to, subject, date, body, threadId, messageIdHeader}. " +
        "Use this to read the email before categorizing or drafting a reply.",
    example = """{"tool":"gmail.get","args":{"id":"18d4f0a7c8a91234"}}""",
    schema = ToolSchema(listOf(
        ArgSpec("id", ArgType.STRING, required = true, description = "message id"),
    )),
    execute = { args ->
        val id = args["id"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'id'")
        val msg = gmail.getMessage(id)
        buildJsonObject {
            put("id", JsonPrimitive(msg.id))
            put("threadId", JsonPrimitive(msg.threadId))
            put("from", JsonPrimitive(msg.from))
            put("to", JsonPrimitive(msg.to))
            put("subject", JsonPrimitive(msg.subject))
            put("date", JsonPrimitive(msg.date))
            put("body", JsonPrimitive(msg.body.take(8000))) // cap so it fits in context
            put("messageIdHeader", JsonPrimitive(msg.messageIdHeader ?: ""))
        }
    },
)

fun gmailSetPriorityTool(gmail: GmailService): Tool = Tool(
    name = "gmail.set_priority",
    description = "Applies a priority label to one OR many Gmail messages at once. " +
        "Args: priority (one of 'high', 'low', or 'none' to clear) plus EITHER id (single message id) " +
        "OR ids (array of message ids — label them all in one call). Creates the labels on first use. " +
        "Prefer the ids array to label every high (or every low) message in a single call.",
    example = """{"tool":"gmail.set_priority","args":{"ids":["18d4f0a7c8a91234","18d4f0b1c9a05678"],"priority":"high"}}""",
    schema = ToolSchema(listOf(
        ArgSpec("ids", ArgType.STRING_ARRAY, aliases = listOf("id"), description = "message ids"),
        ArgSpec("priority", ArgType.ENUM, required = true, enumValues = listOf("high", "low", "none")),
    )),
    execute = { args ->
        // Accept a single id or a batch of ids.
        val ids: List<String> = buildList {
            args["id"]?.jsonPrimitive?.contentOrNull?.let { add(it) }
            (args["ids"] as? kotlinx.serialization.json.JsonArray)?.forEach {
                it.jsonPrimitive.contentOrNull?.let { s -> add(s) }
            }
        }.distinct()
        if (ids.isEmpty()) throw IllegalArgumentException("missing 'id' or 'ids'")
        val priority = args["priority"]?.jsonPrimitive?.contentOrNull?.lowercase()
            ?: throw IllegalArgumentException("missing 'priority'")
        val highId = gmail.getOrCreateLabel(PRIORITY_HIGH_LABEL)
        val lowId = gmail.getOrCreateLabel(PRIORITY_LOW_LABEL)
        val (add, remove) = when (priority) {
            "high" -> listOf(highId) to listOf(lowId)
            "low" -> listOf(lowId) to listOf(highId)
            "none", "clear" -> emptyList<String>() to listOf(highId, lowId)
            else -> throw IllegalArgumentException("priority must be 'high', 'low', or 'none'")
        }
        var labeled = 0
        for (id in ids) {
            runCatching { gmail.modifyLabels(id, add, remove) }.onSuccess { labeled++ }
        }
        buildJsonObject {
            put("labeled", JsonPrimitive(labeled))
            put("priority", JsonPrimitive(priority))
            put("ok", JsonPrimitive(labeled > 0))
        }
    },
)

fun gmailCreateDraftTool(gmail: GmailService): Tool = Tool(
    name = "gmail.create_draft",
    description = "Creates a Gmail draft (saved to Drafts, not sent). " +
        "Args: body (required), subject. " +
        "to is OPTIONAL when reply_to_id is given — the recipient, subject (Re: …), and threading " +
        "are filled in automatically from the original message. Pass reply_to_id whenever replying. " +
        "Returns: {draft_id, to, subject}. Use gmail.send_draft afterwards to actually send (user confirms).",
    example = """{"tool":"gmail.create_draft","args":{"reply_to_id":"18d4f0a7c8a91234","body":"Hi Alice, ..."}}""",
    schema = ToolSchema(listOf(
        ArgSpec("body", ArgType.STRING, required = true),
        ArgSpec("to", ArgType.STRING, description = "derived from reply_to_id if omitted"),
        ArgSpec("subject", ArgType.STRING),
        ArgSpec("reply_to_id", ArgType.STRING),
    )),
    execute = { args ->
        val body = args["body"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'body'")
        val replyToId = args["reply_to_id"]?.jsonPrimitive?.contentOrNull
        // Fetch the original once (if replying) so we can auto-fill recipient,
        // subject, and threading headers — the model often omits or mangles these.
        val orig = replyToId?.let { gmail.getMessage(it) }
        val to = args["to"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { bareEmail(it) }
            ?: orig?.from?.let { bareEmail(it) }
            ?: throw IllegalArgumentException("missing 'to' (and no reply_to_id to derive it from)")
        val subject = args["subject"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: orig?.subject?.let { if (it.startsWith("Re:", ignoreCase = true)) it else "Re: $it" }
            ?: ""
        val draftId = gmail.createDraft(to, subject, body, orig?.threadId, orig?.messageIdHeader)
        buildJsonObject {
            put("draft_id", JsonPrimitive(draftId))
            put("to", JsonPrimitive(to))
            put("subject", JsonPrimitive(subject))
        }
    },
)

fun gmailSendDraftTool(gmail: GmailService, gate: SendConsentGate): Tool = Tool(
    name = "gmail.send_draft",
    description = "Sends a previously-created draft. Args: draft_id, to (for the confirmation screen), subject, body. " +
        "ALWAYS pops a confirmation dialog the user must approve before the email leaves. " +
        "Returns: {sent: true, message_id} on approval, or {sent: false, reason:'cancelled'} if the user denied. " +
        "Use this only after gmail.create_draft and after explicit user intent to send.",
    example = """{"tool":"gmail.send_draft","args":{"draft_id":"r-1234","to":"alice@example.com","subject":"Re: Status","body":"Hi Alice, ..."}}""",
    schema = ToolSchema(listOf(
        ArgSpec("draft_id", ArgType.STRING, required = true),
        ArgSpec("to", ArgType.STRING),
        ArgSpec("subject", ArgType.STRING),
        ArgSpec("body", ArgType.STRING),
    )),
    execute = { args ->
        val draftId = args["draft_id"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'draft_id'")
        val to = args["to"]?.jsonPrimitive?.contentOrNull ?: ""
        val subject = args["subject"]?.jsonPrimitive?.contentOrNull ?: ""
        val body = args["body"]?.jsonPrimitive?.contentOrNull ?: ""
        val approved = gate.requestApproval(draftId, to, subject, body)
        if (!approved) {
            return@Tool buildJsonObject {
                put("sent", JsonPrimitive(false))
                put("reason", JsonPrimitive("cancelled"))
            }
        }
        val messageId = gmail.sendDraft(draftId)
        buildJsonObject {
            put("sent", JsonPrimitive(true))
            put("message_id", JsonPrimitive(messageId))
        }
    },
)
