package com.privateai.gallery.ui.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.privateai.gallery.ui.theme.KnitTheme
import com.privateai.gallery.voice.VoiceAssistant

/**
 * Full-screen GPT/Perplexity-style voice mode. An animated orb reflects the
 * pipeline phase — gentle pulse while listening, faster ripple while speaking,
 * spinner while transcribing/thinking. Tap the orb to interrupt a reply.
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
            VoiceAssistant.Phase.TRANSCRIBING -> "Got it"
            VoiceAssistant.Phase.THINKING -> "Thinking…"
            VoiceAssistant.Phase.SPEAKING -> "Speaking — tap to interrupt"
            VoiceAssistant.Phase.IDLE -> "Starting…"
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(KnitTheme.colors.backgroundApp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(28.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            VoiceOrb(
                phase = phase,
                busy = preparing,
                onTap = { if (phase == VoiceAssistant.Phase.SPEAKING) vm.interrupt() },
            )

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
                "Speak naturally — pause when you're done. Talk over it to interrupt.",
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

/** Animated orb. Concentric pulsing rings whose speed + colour track [phase]. */
@Composable
private fun VoiceOrb(
    phase: VoiceAssistant.Phase,
    busy: Boolean,
    onTap: () -> Unit,
) {
    val color = when (phase) {
        VoiceAssistant.Phase.LISTENING -> KnitTheme.colors.peach700
        VoiceAssistant.Phase.SPEAKING -> KnitTheme.colors.plum700
        else -> KnitTheme.colors.plum500
    }
    // Pulse cadence: slow when idle/listening, quick when speaking.
    val periodMs = when (phase) {
        VoiceAssistant.Phase.SPEAKING -> 700
        VoiceAssistant.Phase.LISTENING -> 1600
        else -> 1200
    }
    val animate = phase == VoiceAssistant.Phase.LISTENING || phase == VoiceAssistant.Phase.SPEAKING

    val transition = rememberInfiniteTransition(label = "orb")
    val ringScale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (animate) 1.6f else 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ringScale",
    )
    val ringAlpha by transition.animateFloat(
        initialValue = if (animate) 0.45f else 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ringAlpha",
    )
    // Core gently breathes.
    val coreScale by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (animate) 1.08f else 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "coreScale",
    )

    val interaction = remember { MutableInteractionSource() }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(220.dp)) {
        // Expanding ripple ring.
        Box(
            modifier = Modifier
                .size(170.dp)
                .scale(ringScale)
                .alpha(ringAlpha)
                .clip(CircleShape)
                .background(color),
        )
        // Solid core (tappable to interrupt).
        Box(
            modifier = Modifier
                .size(170.dp)
                .scale(coreScale)
                .clip(CircleShape)
                .background(color)
                .clickable(interactionSource = interaction, indication = null, onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            if (busy || phase == VoiceAssistant.Phase.THINKING || phase == VoiceAssistant.Phase.TRANSCRIBING) {
                CircularProgressIndicator(color = KnitTheme.colors.cream, strokeWidth = 3.dp)
            } else {
                Text(
                    if (phase == VoiceAssistant.Phase.SPEAKING) "🔊" else "🎙",
                    style = KnitTheme.typography.h1,
                )
            }
        }
    }
}
