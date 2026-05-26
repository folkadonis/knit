package com.privateai.gallery.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

fun contactsSearchTool(context: Context): Tool = Tool(
    name = "contacts_search",
    description = "Searches device contacts by name. Requires READ_CONTACTS permission. " +
        "Args: query (name to search, partial match), max_results (1–10, default 5).",
    example = """{"tool":"contacts_search","args":{"query":"Folk"}}""",
    execute = { args ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@Tool buildJsonObject {
                put("error", JsonPrimitive("READ_CONTACTS permission not granted. Go to Android Settings > Apps > Knit > Permissions."))
            }
        }
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val maxResults = args["max_results"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        withContext(Dispatchers.IO) { searchContacts(context, query, maxResults) }
    },
)

private fun searchContacts(context: Context, query: String, maxResults: Int): kotlinx.serialization.json.JsonObject {
    val results = mutableListOf<kotlinx.serialization.json.JsonObject>()
    runCatching {
        val uri = ContactsContract.Contacts.CONTENT_FILTER_URI.buildUpon()
            .appendPath(query)
            .build()
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.HAS_PHONE_NUMBER,
        )
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext() && results.size < maxResults) {
                val id = cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID))
                val name = cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY))
                    ?: return@use
                val hasPhone = cursor.getInt(cursor.getColumnIndexOrThrow(ContactsContract.Contacts.HAS_PHONE_NUMBER)) > 0
                val phones = if (hasPhone) queryPhones(context, id) else emptyList()
                val emails = queryEmails(context, id)
                results += buildJsonObject {
                    put("name", JsonPrimitive(name))
                    if (phones.isNotEmpty()) put("phones", buildJsonArray { phones.forEach { add(JsonPrimitive(it)) } })
                    if (emails.isNotEmpty()) put("emails", buildJsonArray { emails.forEach { add(JsonPrimitive(it)) } })
                }
            }
        }
    }
    return buildJsonObject {
        put("query", JsonPrimitive(query))
        put("count", JsonPrimitive(results.size))
        put("contacts", buildJsonArray { results.forEach { add(it) } })
    }
}

private fun queryPhones(context: Context, contactId: String): List<String> {
    val phones = mutableListOf<String>()
    context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
        "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
        arrayOf(contactId),
        null,
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            cursor.getString(0)?.let { phones += it }
        }
    }
    return phones.take(3)
}

private fun queryEmails(context: Context, contactId: String): List<String> {
    val emails = mutableListOf<String>()
    context.contentResolver.query(
        ContactsContract.CommonDataKinds.Email.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
        "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
        arrayOf(contactId),
        null,
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            cursor.getString(0)?.let { emails += it }
        }
    }
    return emails.take(3)
}
