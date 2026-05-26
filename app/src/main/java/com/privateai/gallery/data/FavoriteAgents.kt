package com.privateai.gallery.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Set of agent IDs the user has starred. Persisted in SharedPreferences so the
 * choice survives process restart without needing a DB schema. Empty by
 * default — every agent treated equally until the user opts a few to the top.
 */
@Singleton
class FavoriteAgents @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _ids = MutableStateFlow(loadIds())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    fun toggle(agentId: String) {
        val next = _ids.value.toMutableSet()
        if (!next.add(agentId)) next.remove(agentId)
        _ids.value = next
        prefs.edit().putStringSet(KEY_IDS, next).apply()
    }

    fun isFavorite(agentId: String): Boolean = agentId in _ids.value

    fun remove(agentId: String) {
        val next = _ids.value - agentId
        _ids.value = next
        prefs.edit().putStringSet(KEY_IDS, next).apply()
    }

    private fun loadIds(): Set<String> =
        prefs.getStringSet(KEY_IDS, emptySet())?.toSet() ?: emptySet()

    private companion object {
        const val PREFS = "favorite_agents_prefs"
        const val KEY_IDS = "ids"
    }
}
