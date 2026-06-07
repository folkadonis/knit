package com.privateai.gallery.inference

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Maps a built-in agent id to its [Playbook]. An agent with a playbook runs as a
 * deterministic pipeline ([ReliabilityRuntime.runPlaybook]); any agent not listed
 * here (and all custom agents) runs guarded autonomy ([ReliabilityRuntime.run]).
 */
object AgentPlaybooks {
    private val byId: Map<String, Playbook> = mapOf(
        "seed-money-coach" to moneyCoach(),
        "seed-email-triage" to emailTriage(),
    )

    fun forAgent(agentId: String): Playbook? = byId[agentId]
}

// ── Money Coach ──────────────────────────────────────────────────────────────
// Deterministic: the framework reads transaction SMS, renders the hard figures,
// and the model only writes the judgment around them — grounded so it cannot
// fabricate a number.

private fun moneyCoach(): Playbook = playbook {
    tool("sms.read_transactions", bind = "txns") { ctx ->
        buildJsonObject { put("days", JsonPrimitive(moneyDays(ctx.userText))) }
    }
    branch({ it.hasError("txns") }, then = {
        finish {
            "I need SMS access to read your transaction alerts — tap Allow on the prompt " +
                "(everything is analysed on your phone, nothing is uploaded), then ask me again."
        }
    })
    branch({ (it.int("txns", "transaction_count") ?: 0) == 0 }, then = {
        finish {
            "I didn't find any bank/UPI transaction SMS to analyse in that period. Check that " +
                "your bank's SMS alerts aren't deleted, or paste a statement and I'll work from that."
        }
    })
    render(bind = "facts") { renderMoneyFacts(it.obj("txns")!!) }
    llm(groundFrom = listOf("txns")) { ctx ->
        "Using ONLY these figures (all in ₹), write the spending analysis. Copy every amount " +
            "exactly — never invent, round, or recompute a number.\n\n" + ctx.text("facts")
    }
}

/** Picks the lookback window from the user's phrasing; defaults to a full year
 *  so annual subscriptions are caught. */
private fun moneyDays(userText: String): Int {
    val t = userText.lowercase()
    return when {
        "week" in t -> 7
        "quarter" in t || "3 month" in t || "three month" in t || "90 day" in t -> 90
        "month" in t -> 30
        else -> 365
    }
}

// ── Email Triage ─────────────────────────────────────────────────────────────
// Framework reads the inbox, the model makes ONE classification decision (JSON),
// and the framework applies the labels + drafts and writes a deterministic
// summary — so it can't quit after the first tool or mislabel via a bad loop.

private fun emailTriage(): Playbook = playbook {
    tool("gmail.list_unread", bind = "inbox") { buildJsonObject { put("max", JsonPrimitive(10)) } }
    branch({ it.hasError("inbox") }, then = {
        finish { "Open Settings → Gmail and connect your account, then ask me to triage again." }
    })
    branch({ (it.int("inbox", "count") ?: 0) == 0 }, then = {
        finish { "📭 Your unread inbox is clear — nothing to triage." }
    })
    render(bind = "inbox_text") { renderInbox(it.obj("inbox")!!) }
    llmJson(bind = "plan") { ctx ->
        "Classify each unread message below. Return ONLY this JSON object:\n" +
            "{\"high\":[ids that are urgent — a real person needing a reply, a deadline/meeting/" +
            "bill/security alert, boss/customer/co-founder/family], " +
            "\"low\":[ids that are newsletters, marketing, or automated notices], " +
            "\"drafts\":[{\"id\":\"<a high id that needs a reply>\",\"body\":\"<1-3 sentence reply: " +
            "terse, friendly, decisive, no signature>\"}]}\n\nMessages:\n" + ctx.text("inbox_text")
    }
    branch({ it.strList("plan", "high").isNotEmpty() }, then = {
        tool("gmail.set_priority", bind = "_hi") { ctx ->
            buildJsonObject {
                put("priority", JsonPrimitive("high"))
                put("ids", JsonArray(ctx.strList("plan", "high").map { JsonPrimitive(it) }))
            }
        }
    })
    branch({ it.strList("plan", "low").isNotEmpty() }, then = {
        tool("gmail.set_priority", bind = "_lo") { ctx ->
            buildJsonObject {
                put("priority", JsonPrimitive("low"))
                put("ids", JsonArray(ctx.strList("plan", "low").map { JsonPrimitive(it) }))
            }
        }
    })
    forEach({ it.arr("plan", "drafts") }) { draft ->
        tool("gmail.create_draft", bind = "_draft") {
            buildJsonObject {
                draft["id"]?.let { put("reply_to_id", it) }
                draft["body"]?.let { put("body", it) }
            }
        }
    }
    finish { ctx ->
        val high = ctx.strList("plan", "high").size
        val low = ctx.strList("plan", "low").size
        val drafts = ctx.arr("plan", "drafts").size
        "📥 Triaged your unread inbox\n🔴 High priority: $high\n🟢 Low priority: $low\n" +
            "✍️ Drafts ready: $drafts" +
            if (drafts > 0) " — review and send them from Gmail → Drafts." else "."
    }
}

/** Renders the unread listing into a compact, id-tagged block for classification. */
fun renderInbox(inbox: JsonObject): String {
    val msgs = inbox["messages"] as? JsonArray ?: return "(no messages)"
    return msgs.joinToString("\n") { el ->
        val o = el as JsonObject
        "• id=${o.strOf("id")} | ${o.strOf("email")} | ${o.strOf("subject")} — ${o.strOf("snippet")?.take(120)}"
    }
}

private fun JsonObject.numOf(key: String): String? =
    (this[key] as? JsonPrimitive)?.content
private fun JsonObject.strOf(key: String): String? =
    (this[key] as? JsonPrimitive)?.content

/** Renders the SMS summary JSON into a compact, copy-exact fact block. */
fun renderMoneyFacts(txns: JsonObject): String {
    val sb = StringBuilder()
    sb.appendLine("Window: ${txns.numOf("window_days") ?: "365"} days · ${txns.numOf("transaction_count") ?: "0"} transactions")
    sb.appendLine(
        "Total spent: ₹${txns.numOf("total_spent") ?: "0"} · " +
            "Received: ₹${txns.numOf("total_received") ?: "0"} · " +
            "Net: ₹${txns.numOf("net") ?: "0"}",
    )
    (txns["by_category"] as? JsonObject)?.takeIf { it.isNotEmpty() }?.let { cat ->
        sb.appendLine("By category: " + cat.entries.joinToString(", ") { e ->
            "${e.key} ₹${(e.value as? JsonPrimitive)?.content ?: "0"}"
        })
    }
    (txns["top_merchants"] as? JsonArray)?.takeIf { it.isNotEmpty() }?.let { arr ->
        sb.appendLine("Top merchants: " + arr.joinToString(", ") { el ->
            val o = el as JsonObject
            "${o.strOf("name")} ₹${o.numOf("spent")} (${o.numOf("count")})"
        })
    }
    (txns["subscriptions"] as? JsonArray)?.takeIf { it.isNotEmpty() }?.let { arr ->
        sb.appendLine(
            "Subscriptions (₹${txns.numOf("monthly_subscription_cost") ?: "0"}/mo): " +
                arr.joinToString(", ") { el ->
                    val o = el as JsonObject
                    "${o.strOf("name")} ₹${o.numOf("amount")} ${o.strOf("cadence")}"
                },
        )
    }
    return sb.toString().trim()
}
