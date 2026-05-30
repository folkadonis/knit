package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import com.privateai.gallery.gmail.GmailAuth
import com.privateai.gallery.gmail.GmailConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class GmailConnectViewModel @Inject constructor(
    private val auth: GmailAuth,
    private val config: GmailConfig,
) : ViewModel() {
    val connectedEmail: StateFlow<String?> = auth.connectedEmail
    val clientId: StateFlow<String> = config.clientId

    fun saveClientId(id: String) = config.setClientId(id)
    fun clearClientId() {
        // Clearing the Client ID also forces a sign-out — any cached tokens
        // would be useless against a different OAuth client anyway.
        auth.signOut()
        config.clearClientId()
    }

    fun disconnect() = auth.signOut()
}
