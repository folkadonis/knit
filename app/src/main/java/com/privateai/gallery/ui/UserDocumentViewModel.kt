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
 * Surfaces the user-imported document to the UI: read-only state plus a
 * couple of action triggers. The actual file I/O lives in [UserDocumentStore].
 */
@HiltViewModel
class UserDocumentViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: UserDocumentStore,
) : ViewModel() {

    val imported: StateFlow<UserDocumentStore.Imported?> = store.imported

    /** Result of the last import attempt; null while idle / successful. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun import(uri: Uri) {
        val displayName = resolveDisplayName(uri)
        viewModelScope.launch {
            _error.value = null
            try {
                store.importFromUri(uri, displayName)
            } catch (e: Exception) {
                _error.value = e.message ?: "Could not read that file."
            }
        }
    }

    fun clear() {
        viewModelScope.launch { store.clear() }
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
