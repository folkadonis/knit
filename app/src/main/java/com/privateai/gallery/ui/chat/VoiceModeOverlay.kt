package com.privateai.gallery.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.privateai.gallery.ui.theme.KnitTheme
import com.privateai.gallery.voice.VoiceAssistant

/**
 * Full-screen hands-free voice mode. Starts the VoiceAssistant loop on first
 * composition (downloading models if needed) and tears it down on dismiss.
 * The big circle + status line reflect the pipeline phase.
 */
@Composable
fun VoiceModeOverlay(
    respond: suspend (String) -> String,
    onClose: () -> Unit,
    vm: VoiceModeViewModel = hiltViewModel(),
) {
    val phase by vm.phase.collectAsState()
    val heard by vm.lastHeard.collectAsState()
    val preparing by vm.preparing.collectAsState()
    val error by vm.error.collectAsState()

    LaunchedEffect(Unit) { vm.start(respond) }

    val statusLabel = when {
        preparing -> "Downloading voice models…"
        else -> when (phase) {
            VoiceAssistant.Phase.LISTENING -> "Listening…"
            VoiceAssistant.Phase.TRANSCRIBING -> "Got it…"
            VoiceAssistant.Phase.THINKING -> "Thinking…"
            VoiceAssistant.Phase.SPEAKING -> "Speaking…"
            VoiceAssistant.Phase.IDLE -> "Starting…"
        }
    }
    val circleColor = when (phase) {
        VoiceAssistant.Phase.LISTENING -> KnitTheme.colors.peach700
        VoiceAssistant.Phase.SPEAKING -> KnitTheme.colors.plum700
        else -> KnitTheme.colors.plum500
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KnitTheme.colors.backgroundApp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Box(
                modifier = Modifier.size(160.dp).clip(CircleShape).background(circleColor),
                contentAlignment = Alignment.Center,
            ) {
                if (preparing || phase == VoiceAssistant.Phase.THINKING || phase == VoiceAssistant.Phase.TRANSCRIBING) {
                    CircularProgressIndicator(color = KnitTheme.colors.cream, strokeWidth = 3.dp)
                } else {
                    Text(
                        if (phase == VoiceAssistant.Phase.SPEAKING) "🔊" else "🎙",
                        style = KnitTheme.typography.h1,
                    )
                }
            }

            Text(statusLabel, style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)

            if (heard.isNotBlank()) {
                Text(
                    "“$heard”",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.smoke,
                    textAlign = TextAlign.Center,
                )
            }

            error?.let {
                Text(it, style = KnitTheme.typography.caption, color = KnitTheme.colors.danger, textAlign = TextAlign.Center)
            }

            Text(
                "Speak naturally — pause when you're done. Tap below to exit.",
                style = KnitTheme.typography.caption,
                color = KnitTheme.colors.mist,
                textAlign = TextAlign.Center,
            )

            OutlinedButton(onClick = { vm.stop(); onClose() }) {
                Text("End voice mode", color = KnitTheme.colors.plum900)
            }
        }
    }
}
