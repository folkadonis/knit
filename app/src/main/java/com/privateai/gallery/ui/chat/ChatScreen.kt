package com.privateai.gallery.ui.chat

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.privateai.gallery.ui.theme.KnitTheme

@Composable
fun ChatScreen(
    viewModel: ChatViewModel = hiltViewModel(),
    examples: List<String> = emptyList(),
    requestsSms: Boolean = false,
) {
    val state by viewModel.uiState.collectAsState()
    val expandedArtifact by viewModel.expandedArtifact.collectAsState()
    var input by remember { mutableStateOf("") }
    val context = LocalContext.current

    // Money Coach needs SMS to read transaction alerts. Ask up-front (once) so
    // the grant is done before the model calls the tool — much smoother than
    // bouncing the user to system Settings mid-conversation.
    val smsPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* tool reports its own status if denied */ }
    LaunchedEffect(requestsSms) {
        if (requestsSms) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.READ_SMS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) smsPermission.launch(android.Manifest.permission.READ_SMS)
        }
    }
    var voiceMode by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // True when the last message is at least partially in view. Used to gate
    // auto-scroll so streaming tokens don't yank the user down while they're
    // scrolled up to re-read something.
    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= total - 1
        }
    }

    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.content) {
        if (state.messages.isNotEmpty() && isAtBottom) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        if (state.messages.isEmpty() && examples.isNotEmpty()) {
            EmptyChatHints(
                examples = examples,
                enabled = !state.generating,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
                onSend = { text -> viewModel.send(text) },
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
                ) {
                    itemsIndexed(state.messages, key = { idx, _ -> idx }) { idx, msg ->
                        val isLast = idx == state.messages.size - 1
                        // Edit is allowed on the last user turn — whether it's
                        // truly last (assistant hasn't replied) or second-to-last
                        // (the assistant just finished).
                        val isLastUser = msg.role == "user" && (
                            isLast || (
                                idx == state.messages.size - 2 &&
                                    state.messages.last().role == "assistant"
                                )
                            )
                        MessageBubble(
                            msg = msg,
                            onRegenerate = if (isLast && !state.generating && msg.role == "assistant") {
                                { viewModel.regenerateLast() }
                            } else null,
                            onEdit = if (isLastUser && !state.generating) {
                                {
                                    viewModel.editLastUser()?.let { input = it }
                                }
                            } else null,
                            onExpandArtifact = { viewModel.expandArtifact(it) },
                        )
                    }
                }
                // Jump-to-latest pill. Visible only when the user has scrolled
                // up away from the tail — otherwise the existing auto-scroll
                // keeps them at the bottom and the pill would be noise.
                if (!isAtBottom && state.messages.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = KnitTheme.colors.brandPrimary,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .clickable {
                                scope.launch {
                                    listState.animateScrollToItem(state.messages.size - 1)
                                }
                            },
                    ) {
                        Text(
                            text = "↓  Latest",
                            style = KnitTheme.typography.caption,
                            color = KnitTheme.colors.cream,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        ChatInputBar(
            input = input,
            onInputChange = { input = it },
            enabled = !state.generating,
            generating = state.generating,
            onSend = {
                val text = input.trim()
                if (text.isNotEmpty()) {
                    viewModel.send(text)
                    input = ""
                }
            },
            onStop = { viewModel.stop() },
            onVoiceMode = { voiceMode = true },
            supportsImages = viewModel.supportsImages(),
            onAttachImage = { bytes -> viewModel.attachImage(bytes) },
        )
    }

    if (voiceMode) {
        VoiceModeOverlay(
            respond = { spoken -> viewModel.voiceReply(spoken) },
            onClose = { voiceMode = false },
        )
    }

    if (expandedArtifact != null) {
        ArtifactFullScreenDialog(
            artifact = expandedArtifact!!,
            onDismiss = { viewModel.closeArtifact() },
        )
    }
}

@Composable
private fun EmptyChatHints(
    examples: List<String>,
    enabled: Boolean,
    onSend: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "START WITH ONE OF THESE",
            style = KnitTheme.typography.overline,
            color = KnitTheme.colors.smoke,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        examples.forEach { example ->
            AssistChip(
                onClick = { if (enabled) onSend(example) },
                enabled = enabled,
                label = {
                    Text(
                        example,
                        style = KnitTheme.typography.body,
                        maxLines = 4,
                    )
                },
                shape = RoundedCornerShape(KnitTheme.radius.lg),
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = KnitTheme.colors.surfaceWhite,
                    labelColor = KnitTheme.colors.ink,
                ),
                border = AssistChipDefaults.assistChipBorder(
                    enabled = enabled,
                    borderColor = KnitTheme.colors.borderDefault,
                    borderWidth = 1.dp,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Spec'd chat bubble shape — `RoundedCornerShape(18, 18, sharp, 18)` for the
 * speaker's tail corner. User bubble right-aligned in Plum 50; assistant
 * bubble left-aligned on warm white with a hairline Linen border.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: ChatMessage,
    onRegenerate: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onExpandArtifact: (ArtifactContent) -> Unit = {},
) {
    val isUser = msg.role == "user"
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val copyToClipboard: () -> Unit = {
        // Copy the raw model output (markdown source preserved) so code blocks
        // and formatting paste cleanly into other apps.
        clipboard.setText(AnnotatedString(msg.content))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
    val bubbleShape = if (isUser) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp)
    }
    val container = if (isUser) KnitTheme.colors.plum50 else KnitTheme.colors.surfaceWhite
    val textColor = if (isUser) KnitTheme.colors.plum900 else KnitTheme.colors.ink

    // Split assistant replies on optional <think>...</think> reasoning blocks.
    val split = remember(isUser, msg.content) {
        if (isUser) ReasoningSplit(null, msg.content) else ReasoningParser.parse(msg.content)
    }
    var userExpanded by remember { mutableStateOf(false) }
    // Auto-expand while the model is still mid-thinking (answer hasn't started).
    val reasoningExpanded = userExpanded || (split.reasoning != null && split.answer.isEmpty())

    Column(modifier = Modifier.fillMaxWidth()) {
        if (!isUser && split.reasoning != null) {
            ReasoningBlock(
                text = split.reasoning,
                expanded = reasoningExpanded,
                onToggle = { userExpanded = !userExpanded },
                modifier = Modifier.padding(end = 48.dp, bottom = 6.dp),
            )
        }
        val showLoopLoader = !isUser && msg.content.isEmpty() && split.reasoning == null
        val display = when {
            isUser -> msg.content
            split.answer.isNotEmpty() -> split.answer
            split.reasoning != null -> "💭 Thinking…"
            else -> msg.content
        }
        val textStyle = KnitTheme.typography.body.copy(color = textColor)
        val hasArtifacts = !isUser && !showLoopLoader && ArtifactParser.hasArtifacts(display)
        val segments = remember(hasArtifacts, display) {
            if (hasArtifacts) ArtifactParser.parse(display) else null
        }

        if (hasArtifacts && segments != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                segments.forEach { segment ->
                    when (segment) {
                        is MessageSegment.Text -> Surface(
                            shape = bubbleShape,
                            color = container,
                            border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.linen),
                            modifier = Modifier
                                .padding(end = 48.dp)
                                .clip(bubbleShape)
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = copyToClipboard,
                                    onLongClickLabel = "Copy",
                                ),
                        ) {
                            MarkdownText(
                                text = segment.content,
                                baseStyle = textStyle,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                        is MessageSegment.Artifact -> ArtifactCard(
                            type = segment.type,
                            title = segment.title,
                            content = segment.content,
                            onExpand = {
                                onExpandArtifact(ArtifactContent(segment.type, segment.title, segment.content))
                            },
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
            ) {
                Surface(
                    shape = bubbleShape,
                    color = container,
                    border = if (!isUser) {
                        androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.linen)
                    } else null,
                    modifier = Modifier
                        .padding(start = if (isUser) 48.dp else 0.dp, end = if (isUser) 0.dp else 48.dp)
                        .clip(bubbleShape)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = copyToClipboard,
                            onLongClickLabel = "Copy",
                        ),
                ) {
                    when {
                        showLoopLoader -> com.privateai.gallery.ui.InlineLoopLoader(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .size(52.dp, 32.dp),
                        )
                        isUser || split.answer.isEmpty() ->
                            Text(
                                text = display,
                                style = textStyle,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        else ->
                            MarkdownText(
                                text = display,
                                baseStyle = textStyle,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                    }
                }
            }
        }
        // Edit affordance under the last user message — pulls the text back
        // into the input field and clears the user+assistant pair from history.
        if (isUser && onEdit != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "✎ Edit",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.brandPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onEdit)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        // Latency + token count under assistant replies once generation finishes.
        if (!isUser && msg.latencyMs != null && msg.tokens != null && msg.tokens > 0) {
            val seconds = msg.latencyMs / 1000.0
            val tps = if (seconds > 0.05) msg.tokens / seconds else 0.0
            val ttftPart = msg.ttftMs?.let { " · first ${"%.1f".format(it / 1000.0)}s" } ?: ""
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            ) {
                Text(
                    text = "%.1fs · %d tokens · %.1f tok/s%s".format(seconds, msg.tokens, tps, ttftPart),
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                    modifier = Modifier.weight(1f),
                )
                if (onRegenerate != null) {
                    Text(
                        text = "↻ Regenerate",
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.brandPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRegenerate)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/** Collapsible "💭 Reasoning" chip shown above an assistant bubble when the
 *  model emitted a <think>...</think> block. */
@Composable
private fun ReasoningBlock(
    text: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(KnitTheme.colors.linen)
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = if (expanded) "💭 Reasoning  ▾" else "💭 Reasoning  ▸",
                style = KnitTheme.typography.caption,
                color = KnitTheme.colors.smoke,
            )
        }
        if (expanded) {
            if (text.isEmpty()) {
                Text(
                    text = "…",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                    modifier = Modifier.padding(start = 10.dp, top = 6.dp, end = 8.dp),
                )
            } else {
                MarkdownText(
                    text = text,
                    baseStyle = KnitTheme.typography.caption.copy(color = KnitTheme.colors.smoke),
                    modifier = Modifier.padding(start = 10.dp, top = 6.dp, end = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    input: String,
    onInputChange: (String) -> Unit,
    enabled: Boolean,
    generating: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoiceMode: () -> Unit,
    supportsImages: Boolean = false,
    onAttachImage: (ByteArray?) -> Unit = {},
) {
    val context = LocalContext.current
    var imageAttached by remember { mutableStateOf(false) }
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) { onAttachImage(bytes); imageAttached = true }
        }
    }
    // On-device speech-to-text via sherpa-onnx Whisper — audio never leaves the
    // device (unlike the old system recognizer, which streamed to Google).
    val voiceVm: VoiceInputViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val voiceState by voiceVm.state.collectAsState()
    val sttProgress by voiceVm.downloadProgress.collectAsState()
    val pendingVoiceText by voiceVm.pendingText.collectAsState()

    // When transcription finishes, append the text to the input field.
    LaunchedEffect(pendingVoiceText) {
        val heard = voiceVm.consumePending()
        if (!heard.isNullOrBlank()) {
            onInputChange(if (input.isBlank()) heard else "$input $heard".trim())
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) voiceVm.startRecording { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
        else Toast.makeText(context, "Microphone permission is needed for voice input", Toast.LENGTH_LONG).show()
    }

    val onMic = {
        when (voiceState) {
            VoiceInputViewModel.State.RECORDING -> voiceVm.stopRecording()
            VoiceInputViewModel.State.TRANSCRIBING -> { /* busy — ignore taps */ }
            VoiceInputViewModel.State.IDLE -> {
                if (!voiceVm.isModelReady()) {
                    Toast.makeText(
                        context,
                        "First enable on-device voice: Settings → Voice → Download model (~101 MB).",
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.RECORD_AUDIO,
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        voiceVm.startRecording { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
                    } else {
                        micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }
            }
        }
        Unit
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Image attach — only for vision models. Turns peach once an image is queued.
        if (supportsImages) {
            Surface(
                shape = CircleShape,
                color = if (imageAttached) KnitTheme.colors.peach700 else KnitTheme.colors.surfaceWhite,
                border = androidx.compose.foundation.BorderStroke(1.dp, KnitTheme.colors.borderEmphasized),
                modifier = Modifier.size(40.dp),
            ) {
                IconButton(onClick = { imagePicker.launch("image/*") }, enabled = enabled, modifier = Modifier.fillMaxSize()) {
                    Text("📷", style = KnitTheme.typography.body)
                }
            }
            Spacer(Modifier.size(6.dp))
        }
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.weight(1f),
            placeholder = {
                Text(if (imageAttached) "Ask about the image…" else "Say something", style = KnitTheme.typography.body, color = KnitTheme.colors.mist)
            },
            enabled = enabled,
            maxLines = 4,
            shape = RoundedCornerShape(24.dp),
            textStyle = KnitTheme.typography.body,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = KnitTheme.colors.borderFocused,
                unfocusedBorderColor = KnitTheme.colors.borderEmphasized,
                focusedContainerColor = KnitTheme.colors.surfaceWhite,
                unfocusedContainerColor = KnitTheme.colors.surfaceWhite,
            ),
        )
        Spacer(Modifier.size(6.dp))
        // On-device mic button. Idle 🎙 → tap to record (turns red ■) → tap to
        // stop → spinner while Whisper transcribes → text drops into the field.
        val recording = voiceState == VoiceInputViewModel.State.RECORDING
        val transcribing = voiceState == VoiceInputViewModel.State.TRANSCRIBING
        Surface(
            shape = CircleShape,
            color = if (recording) KnitTheme.colors.peach700 else KnitTheme.colors.surfaceWhite,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (recording) KnitTheme.colors.peach700 else KnitTheme.colors.borderEmphasized,
            ),
            modifier = Modifier.size(40.dp),
        ) {
            IconButton(
                onClick = onMic,
                enabled = enabled && !transcribing,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (transcribing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = KnitTheme.colors.plum700,
                    )
                } else {
                    Text(
                        if (recording) "■" else "🎙",
                        style = KnitTheme.typography.body,
                        color = if (recording) KnitTheme.colors.cream else KnitTheme.colors.ink,
                    )
                }
            }
        }
        Spacer(Modifier.size(6.dp))
        // Hands-free voice mode — full-screen listen→answer→speak loop.
        Surface(
            shape = CircleShape,
            color = KnitTheme.colors.surfaceWhite,
            border = androidx.compose.foundation.BorderStroke(1.dp, KnitTheme.colors.borderEmphasized),
            modifier = Modifier.size(40.dp),
        ) {
            IconButton(
                onClick = onVoiceMode,
                enabled = enabled && !transcribing,
                modifier = Modifier.fillMaxSize(),
            ) {
                Text("🎧", style = KnitTheme.typography.body)
            }
        }
        Spacer(Modifier.size(6.dp))
        // Flips between send (Plum, ↑) and stop (Peach 700, ■) so the user
        // can abort a runaway reply or a tool loop without backgrounding.
        val isStop = generating
        Surface(
            shape = CircleShape,
            color = when {
                isStop -> KnitTheme.colors.peach700
                enabled && input.isNotBlank() -> KnitTheme.colors.brandPrimary
                else -> KnitTheme.colors.mist
            },
            modifier = Modifier.size(44.dp),
        ) {
            IconButton(
                onClick = if (isStop) onStop else { { onSend(); imageAttached = false } },
                enabled = isStop || (enabled && input.isNotBlank()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    if (isStop) "■" else "↑",
                    style = KnitTheme.typography.h3.copy(textAlign = TextAlign.Center),
                    color = KnitTheme.colors.cream,
                )
            }
        }
    }
}
