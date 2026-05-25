package com.privateai.gallery.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.rag.UserDocumentStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * UI binding for the user document library: read-only library state plus
 * trigger functions for import / setActive / remove / clearAll. The actual
 * file I/O and encryption live in [UserDocumentStore].
 */
@HiltViewModel
class UserDocumentViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: UserDocumentStore,
) : ViewModel() {

    val library: StateFlow<UserDocumentStore.Library> = store.library

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _progress = MutableStateFlow<UserDocumentStore.ImportProgress?>(null)
    val progress: StateFlow<UserDocumentStore.ImportProgress?> = _progress.asStateFlow()

    fun import(uri: Uri) {
        val displayName = resolveDisplayName(uri)
        viewModelScope.launch {
            _error.value = null
            try {
                store.import(uri, displayName) { p -> _progress.value = p }
            } catch (e: Exception) {
                _error.value = e.message ?: "Could not read that file."
            } finally {
                _progress.value = null
            }
        }
    }

    fun setActive(id: String) {
        viewModelScope.launch { store.setActive(id) }
    }

    fun remove(id: String) {
        viewModelScope.launch { store.remove(id) }
    }

    fun clear() {
        viewModelScope.launch { store.clearAll() }
    }

    fun dismissError() { _error.value = null }

    private fun resolveDisplayName(uri: Uri): String {
        val resolver = context.contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    }
}
