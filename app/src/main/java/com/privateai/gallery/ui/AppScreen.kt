package com.privateai.gallery.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.privateai.gallery.ui.theme.KnitTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import com.privateai.gallery.agent.AgentSpec
import com.privateai.gallery.ui.chat.ChatScreen
import com.privateai.gallery.ui.chat.ChatViewModel

@Composable
fun AppScreen(viewModel: MainViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    when (val s = state) {
        is AppState.CheckingModel -> Centered { LoadingBlock("Checking model…") }
        is AppState.LoadingModel -> Centered { LoadingBlock("Loading model…") }

        is AppState.ChoosingModel -> ChoosingModelScreen(state = s, viewModel = viewModel)

        is AppState.Downloading -> Centered {
            Column(
                modifier = Modifier.padding(32.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Downloading model…", style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(
                    progress = { s.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                val downloadedMb = s.downloadedBytes / 1_000_000
                val totalMb = s.totalBytes / 1_000_000
                Text("${s.percent}% • $downloadedMb/$totalMb MB")
            }
        }

        is AppState.ChoosingAgent -> {
            val chatViewModel: ChatViewModel = hiltViewModel()
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "PICK AN AGENT",
                            style = KnitTheme.typography.overline,
                            color = KnitTheme.colors.smoke,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Choose an agent",
                            style = KnitTheme.typography.h1,
                            color = KnitTheme.colors.ink,
                        )
                        Text(
                            viewModel.currentModelName ?: "",
                            style = KnitTheme.typography.caption,
                            color = KnitTheme.colors.smoke,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        TextButton(onClick = { viewModel.openSettings() }) {
                            Text("Settings", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
                        }
                        TextButton(onClick = {
                            chatViewModel.clearAll()
                            viewModel.switchModel()
                        }) {
                            Text("Switch model", color = KnitTheme.colors.smoke, style = KnitTheme.typography.caption)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                s.agents.forEach { agent -> AgentCard(agent, onClick = { viewModel.selectAgent(agent) }) }
            }
        }

        is AppState.Chatting -> ChattingScreen(
            agent = s.agent,
            modelName = viewModel.currentModelName,
            onBackToAgents = { viewModel.backToAgents() },
        )

        is AppState.Settings -> SettingsScreen(
            modelName = viewModel.currentModelName,
            onClose = { viewModel.closeSettings() },
        )

        is AppState.Error -> Centered {
            Column(
                modifier = Modifier.padding(32.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Something went wrong", style = MaterialTheme.typography.titleMedium)
                Text(
                    s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { viewModel.retry() }) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun LoadingBlock(label: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.width(220.dp),
    ) {
        CircularProgressIndicator()
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Spec'd agent gallery card: warm-white surface, hairline Linen border,
 * agent icon in a Plum-50 rounded square on the left, name + description
 * to its right.
 */
@Composable
private fun AgentCard(agent: AgentSpec, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(KnitTheme.radius.lg),
        colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
    ) {
        Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KnitTheme.colors.plum50),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    agent.icon,
                    style = KnitTheme.typography.h2,
                    color = KnitTheme.colors.plum900,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    agent.name,
                    style = KnitTheme.typography.h3,
                    color = KnitTheme.colors.ink,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    agent.description,
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
            }
        }
    }
}

@Composable
private fun ChattingScreen(
    agent: AgentSpec,
    modelName: String?,
    onBackToAgents: () -> Unit,
) {
    val chatViewModel: ChatViewModel = hiltViewModel()
    // For the BYO doc agent, each imported document is its own conversation
    // thread. For every other agent the context is empty and they get a single
    // thread per agent (existing behaviour).
    val context: String = if (agent.agentId == "my-doc") {
        val userDocViewModel: UserDocumentViewModel = hiltViewModel()
        val library by userDocViewModel.library.collectAsState()
        library.activeId ?: ""
    } else ""
    LaunchedEffect(agent.agentId, context) {
        chatViewModel.setAgent(agent.agentId, agent.systemPrompt, agent.usesTools, context)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        // Top bar — hairline under it separates from chat per spec.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KnitTheme.colors.plum50),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    agent.icon,
                    style = KnitTheme.typography.h3,
                    color = KnitTheme.colors.plum900,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(agent.name, style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)
                Text(
                    modelName ?: "",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
            }
            TextButton(onClick = onBackToAgents) {
                Text("Agents", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
            }
        }
        HorizontalDivider(color = KnitTheme.colors.borderDefault, thickness = 0.5.dp)

        if (agent.agentId == "my-doc") {
            UserDocumentBar()
        }

        Box(modifier = Modifier.weight(1f)) {
            ChatScreen(examples = agent.examples)
        }
    }
}

@Composable
private fun UserDocumentBar(viewModel: UserDocumentViewModel = hiltViewModel()) {
    val library by viewModel.library.collectAsState()
    val error by viewModel.error.collectAsState()
    val progress by viewModel.progress.collectAsState()
    val isImporting = progress != null
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.import(uri)
    }
    val acceptedTypes = arrayOf(
        "application/pdf",
        "text/plain",
        "text/markdown",
        "text/*",
        "image/jpeg",
        "image/png",
        "image/webp",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (library.documents.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Pick a PDF, image, or text file to chat with. Scanned PDFs and photos are OCR'd on-device. Your file stays on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { picker.launch(acceptedTypes) },
                        enabled = !isImporting,
                    ) {
                        Text("Pick document")
                    }
                }
            }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(library.documents, key = { it.id }) { doc ->
                    DocChip(
                        doc = doc,
                        isActive = doc.id == library.activeId,
                        onSelect = { if (!isImporting) viewModel.setActive(doc.id) },
                        onRemove = { if (!isImporting) viewModel.remove(doc.id) },
                    )
                }
                item {
                    AssistChip(
                        onClick = { picker.launch(acceptedTypes) },
                        enabled = !isImporting,
                        label = { Text("+ Add") },
                    )
                }
            }
        }
        progress?.let { p ->
            ImportProgressRow(p)
        }
        error?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.clickable { viewModel.dismissError() },
            )
        }
    }
}

@Composable
private fun ChoosingModelScreen(state: AppState.ChoosingModel, viewModel: MainViewModel) {
    val ggufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.sideloadModel(uri)
    }
    var pendingRemoval by remember { mutableStateOf<com.privateai.gallery.model.ModelSpec?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader(overline = "ON THIS DEVICE", title = "Choose a model")
        state.models.forEach { spec ->
            ModelCard(
                spec = spec,
                isDownloaded = spec.modelId in state.downloadedIds,
                onSelect = { viewModel.selectModel(spec) },
                onRequestRemove = { pendingRemoval = spec },
            )
        }

        pendingRemoval?.let { spec ->
            AlertDialog(
                onDismissRequest = { pendingRemoval = null },
                title = { Text("Remove model?", style = KnitTheme.typography.h3) },
                text = {
                    val sizeMb = spec.fileSizeBytes / 1_000_000
                    Text(
                        if (spec.modelId.startsWith("sideloaded-")) {
                            "${spec.displayName} ($sizeMb MB) will be removed from this device. You'll need to re-sideload to use it again."
                        } else {
                            "${spec.displayName} ($sizeMb MB) will be deleted. You can re-download it from the picker."
                        },
                        style = KnitTheme.typography.body,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.removeModel(spec.modelId)
                        pendingRemoval = null
                    }) { Text("Remove", color = KnitTheme.colors.danger) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRemoval = null }) {
                        Text("Cancel", color = KnitTheme.colors.smoke)
                    }
                },
                containerColor = KnitTheme.colors.surfaceWhite,
            )
        }

        Spacer(Modifier.height(8.dp))
        SectionHeader(overline = "FROM YOUR DEVICE", title = null)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(KnitTheme.radius.lg),
            colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
        ) {
            Column(
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Got a .gguf file? Skip the download and load it from your device.",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.ink,
                )
                Text(
                    "Filename should contain \"llama\" or \"qwen\" so the right chat template is picked. Otherwise the Qwen template is used as a fallback.",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                    border = BorderStroke(1.dp, KnitTheme.colors.brandPrimary),
                ) {
                    Text("Sideload .gguf", color = KnitTheme.colors.brandPrimary)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(overline: String, title: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            overline,
            style = KnitTheme.typography.overline,
            color = KnitTheme.colors.smoke,
        )
        if (title != null) {
            Text(
                title,
                style = KnitTheme.typography.h1,
                color = KnitTheme.colors.ink,
            )
        }
    }
}

/** Knit-styled model picker card matching the agent gallery treatment. */
@Composable
private fun ModelCard(
    spec: com.privateai.gallery.model.ModelSpec,
    isDownloaded: Boolean,
    onSelect: () -> Unit,
    onRequestRemove: () -> Unit,
) {
    val isSideloaded = spec.modelId.startsWith("sideloaded-")
    val canRemove = isDownloaded || isSideloaded
    val sizeMb = spec.fileSizeBytes / 1_000_000
    val subtitle = if (isSideloaded) {
        "Sideloaded · $sizeMb MB · ${spec.family}"
    } else {
        "${spec.parametersB}B · $sizeMb MB · ${spec.license}"
    }
    val statusLabel = when {
        isSideloaded -> "Ready"
        isDownloaded -> "Downloaded"
        else -> "Download"
    }
    val statusBg = when {
        isSideloaded -> KnitTheme.colors.plum50
        isDownloaded -> KnitTheme.colors.plum50
        else -> KnitTheme.colors.peach50
    }
    val statusFg = when {
        isSideloaded -> KnitTheme.colors.plum900
        isDownloaded -> KnitTheme.colors.plum900
        else -> KnitTheme.colors.peach900
    }

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
        shape = RoundedCornerShape(KnitTheme.radius.lg),
        colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(spec.displayName, style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                if (!isSideloaded && spec.license.contains("NC", ignoreCase = true)) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "⚠ Non-commercial — research / personal only",
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.danger,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // Status pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(KnitTheme.radius.sm))
                    .background(statusBg)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    statusLabel,
                    style = KnitTheme.typography.caption,
                    color = statusFg,
                )
            }
            if (canRemove) {
                TextButton(
                    onClick = onRequestRemove,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    Text(
                        "×",
                        style = KnitTheme.typography.h2,
                        color = KnitTheme.colors.smoke,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportProgressRow(progress: com.privateai.gallery.rag.UserDocumentStore.ImportProgress) {
    val label = when (progress) {
        is com.privateai.gallery.rag.UserDocumentStore.ImportProgress.Reading ->
            "Reading…"
        is com.privateai.gallery.rag.UserDocumentStore.ImportProgress.OcrImage ->
            "OCR'ing image…"
        is com.privateai.gallery.rag.UserDocumentStore.ImportProgress.OcrPage ->
            "OCR'ing page ${progress.page} of ${progress.totalPages}…"
    }
    val indicator: @Composable () -> Unit = if (progress is com.privateai.gallery.rag.UserDocumentStore.ImportProgress.OcrPage) {
        {
            LinearProgressIndicator(
                progress = { progress.page.toFloat() / progress.totalPages.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else {
        { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        indicator()
    }
}

@Composable
private fun DocChip(
    doc: com.privateai.gallery.rag.UserDocumentStore.DocumentMeta,
    isActive: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = if (isActive) {
        FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    } else FilterChipDefaults.filterChipColors()
    FilterChip(
        selected = isActive,
        onClick = onSelect,
        label = { Text(doc.fileName, maxLines = 1) },
        trailingIcon = {
            TextButton(
                onClick = onRemove,
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text("×", style = MaterialTheme.typography.labelLarge) }
        },
        colors = colors,
    )
}

@Composable
private fun SettingsScreen(
    modelName: String?,
    onClose: () -> Unit,
    mainViewModel: MainViewModel = hiltViewModel(),
    chatViewModel: ChatViewModel = hiltViewModel(),
    userDocViewModel: UserDocumentViewModel = hiltViewModel(),
) {
    val wifiOnly by mainViewModel.wifiOnly.collectAsState()
    val library by userDocViewModel.library.collectAsState()
    val hasDocs = library.documents.isNotEmpty()
    val modelsBytes = remember(modelName) { mainViewModel.downloadedModelsTotalBytes() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "SETTINGS",
                    style = KnitTheme.typography.overline,
                    color = KnitTheme.colors.smoke,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Your knit",
                    style = KnitTheme.typography.h1,
                    color = KnitTheme.colors.ink,
                )
            }
            TextButton(onClick = onClose) {
                Text("Done", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
            }
        }

        SettingsSection("Privacy") {
            BulletLine("On-disk conversations are encrypted (AES-256, Keystore-bound)")
            BulletLine("Imported documents are encrypted on disk")
            BulletLine("Inference runs on-device — no internet during chat")
            Spacer(Modifier.height(8.dp))
            KnitOutlinedButton(
                onClick = { chatViewModel.clearAll() },
                label = "Wipe all conversations",
            )
            KnitOutlinedButton(
                onClick = { userDocViewModel.clear() },
                enabled = hasDocs,
                label = if (hasDocs) "Wipe all imported documents (${library.documents.size})" else "No imported documents",
            )
        }

        SettingsSection("Downloads") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Only download on Wi-Fi",
                        style = KnitTheme.typography.body,
                        color = KnitTheme.colors.ink,
                    )
                    Text(
                        "Protects your mobile data when fetching multi-GB models.",
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.smoke,
                    )
                }
                Switch(checked = wifiOnly, onCheckedChange = { mainViewModel.setWifiOnly(it) })
            }
            Text(
                "Downloaded model files: ${formatBytes(modelsBytes)}",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.ink,
            )
            KnitOutlinedButton(
                onClick = { mainViewModel.wipeAllModelFiles() },
                enabled = modelsBytes > 0,
                label = "Delete all downloaded models",
            )
        }

        SettingsSection("About") {
            Text("Knit", style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)
            Text(
                "Local AI. Woven in.",
                style = KnitTheme.typography.caption,
                color = KnitTheme.colors.smoke,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Current model: ${modelName ?: "none loaded"}",
                style = KnitTheme.typography.caption,
                color = KnitTheme.colors.smoke,
            )
        }
    }
}

/** Section wrapper: overline title + warm-white card containing [content]. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title.uppercase(),
            style = KnitTheme.typography.overline,
            color = KnitTheme.colors.smoke,
            modifier = Modifier.padding(start = 4.dp),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(KnitTheme.radius.lg),
            colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
        ) {
            Column(
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun BulletLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text("•  ", style = KnitTheme.typography.body, color = KnitTheme.colors.brandAccent)
        Text(
            text,
            style = KnitTheme.typography.body,
            color = KnitTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun KnitOutlinedButton(
    onClick: () -> Unit,
    label: String,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(KnitTheme.radius.md),
        border = BorderStroke(
            1.dp,
            if (enabled) KnitTheme.colors.brandPrimary else KnitTheme.colors.mist,
        ),
    ) {
        Text(
            label,
            color = if (enabled) KnitTheme.colors.brandPrimary else KnitTheme.colors.mist,
            style = KnitTheme.typography.body,
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
