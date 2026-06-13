package com.privateai.gallery.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.privateai.gallery.gmail.SendConsentGate
import com.privateai.gallery.ui.theme.KnitTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class GmailSendConsentViewModel @Inject constructor(
    private val gate: SendConsentGate,
) : ViewModel() {
    val pending: StateFlow<SendConsentGate.Pending?> = gate.pending
    fun approve() = gate.approve()
    fun deny() = gate.deny()
}

/**
 * Modal that intercepts gmail.send_draft. Shows the draft's recipient,
 * subject, and body; user taps Send or Cancel. Tap-outside is intentionally
 * disabled — accidental dismiss is a worse failure than one extra tap.
 */
@Composable
fun GmailSendConsentOverlay(
    vm: GmailSendConsentViewModel = hiltViewModel(),
) {
    val pending by vm.pending.collectAsState()
    val p = pending ?: return
    AlertDialog(
        onDismissRequest = { /* require explicit choice */ },
        title = {
            Text("Send this email?", style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LabelRow("To", p.to)
                LabelRow("Subject", p.subject.ifBlank { "(no subject)" })
                Text("Body", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
                Text(
                    p.body.ifBlank { "(empty)" },
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.ink,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { vm.approve() },
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(
                    "Send",
                    color = KnitTheme.colors.brandPrimary,
                    style = KnitTheme.typography.body,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = { vm.deny() },
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(
                    "Cancel",
                    color = KnitTheme.colors.smoke,
                    style = KnitTheme.typography.body,
                )
            }
        },
        containerColor = KnitTheme.colors.surfaceWhite,
    )
}

@Composable
private fun LabelRow(label: String, value: String) {
    Column(modifier = Modifier.padding(bottom = 4.dp)) {
        Text(label, style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
        Text(value, style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
    }
}
