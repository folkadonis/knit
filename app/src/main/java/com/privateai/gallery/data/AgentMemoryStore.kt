package com.privateai.gallery.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AgentMemoryStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("agent_memory", Context.MODE_PRIVATE)

    fun store(namespace: String, key: String, value: String) {
        prefs.edit().putString("$namespace:$key", value).apply()
    }

    fun recall(namespace: String, key: String): String? =
        prefs.getString("$namespace:$key", null)

    fun list(namespace: String): Map<String, String> {
        val prefix = "$namespace:"
        return prefs.all
            .filter { it.key.startsWith(prefix) }
            .mapKeys { it.key.removePrefix(prefix) }
            .mapValues { it.value?.toString() ?: "" }
    }

    fun clear(namespace: String) {
        val prefix = "$namespace:"
        val keys = prefs.all.keys.filter { it.startsWith(prefix) }
        if (keys.isEmpty()) return
        prefs.edit().apply {
            keys.forEach { remove(it) }
        }.apply()
    }
}
