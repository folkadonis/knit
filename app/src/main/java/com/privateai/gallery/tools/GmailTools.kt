package com.privateai.gallery.tools

import com.privateai.gallery.gmail.GmailService
import com.privateai.gallery.gmail.SendConsentGate
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** "Priority/High" gets created on first use and reused. */
private const val PRIORITY_HIGH_LABEL = "Priority/High"
private const val PRIORITY_LOW_LABEL = "Priority/Low"

fun gmailListUnreadTool(gmail: GmailService): Tool = Tool(
    name = "gmail.list_unread",
    description = "Lists the user's unread Gmail messages with sender, subject, snippet, and date. " +
        "Optional args: max (default 10, max 25), query (extra Gmail search filter like 'from:boss' or 'newer_than:1d'). " +
        "Returns: {messages:[{id,from,subject,snippet,date,labels}], count}.",
    example = """{"tool":"gmail.list_unread","args":{"max":10}}""",
    execute = { args ->
        val max = (args["max"]?.jsonPrimitive?.intOrNull ?: 10).coerceIn(1, 25)
        val extra = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val query = if (extra.isNotEmpty()) "is:unread $extra" else "is:unread"
        val list = gmail.listMessages(query, max)
        buildJsonObject {
            put("count", JsonPrimitive(list.size))
            put("messages", buildJsonArray {
                list.forEach { m ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(m.id))
                        put("from", JsonPrimitive(m.from))
                        put("subject", JsonPrimitive(m.subject))
                        put("snippet", JsonPrimitive(m.snippet))
                        put("date", JsonPrimitive(m.date))
                        put("labels", buildJsonArray { m.labelIds.forEach { add(JsonPrimitive(it)) } })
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
    description = "Applies a priority label to a Gmail message. Args: id (message id), " +
        "priority (one of 'high', 'low', or 'none' to clear). Creates the labels on first use. " +
        "Use after categorizing — 'high' for urgent/actionable, 'low' for newsletters/FYI.",
    example = """{"tool":"gmail.set_priority","args":{"id":"18d4f0a7c8a91234","priority":"high"}}""",
    execute = { args ->
        val id = args["id"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'id'")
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
        gmail.modifyLabels(id, add, remove)
        buildJsonObject {
            put("id", JsonPrimitive(id))
            put("priority", JsonPrimitive(priority))
            put("ok", JsonPrimitive(true))
        }
    },
)

fun gmailCreateDraftTool(gmail: GmailService): Tool = Tool(
    name = "gmail.create_draft",
    description = "Creates a Gmail draft (saved to Drafts, not sent). " +
        "Args: to (email address), subject, body. " +
        "Optional: reply_to_id (message id to reply to — adds threading headers automatically). " +
        "Returns: {draft_id, to, subject}. Use gmail.send_draft afterwards to actually send (user is asked to confirm).",
    example = """{"tool":"gmail.create_draft","args":{"to":"alice@example.com","subject":"Re: Status","body":"Hi Alice, ...","reply_to_id":"18d4f0a7c8a91234"}}""",
    execute = { args ->
        val to = args["to"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'to'")
        val subject = args["subject"]?.jsonPrimitive?.contentOrNull ?: ""
        val body = args["body"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'body'")
        val replyToId = args["reply_to_id"]?.jsonPrimitive?.contentOrNull
        val (threadId, inReplyTo) = if (replyToId != null) {
            val orig = gmail.getMessage(replyToId)
            orig.threadId to orig.messageIdHeader
        } else null to null
        val draftId = gmail.createDraft(to, subject, body, threadId, inReplyTo)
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
