package com.privateai.gallery.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

        is AppState.ChoosingModel -> Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Choose a model",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            s.models.forEach { spec ->
                val downloaded = spec.modelId in s.downloadedIds
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.selectModel(spec) },
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(spec.displayName, style = MaterialTheme.typography.titleMedium)
                            val sizeMb = spec.fileSizeBytes / 1_000_000
                            Text(
                                "${spec.parametersB}B • $sizeMb MB • ${spec.license}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(
                            if (downloaded) "Downloaded" else "Download",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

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
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Choose an agent", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            viewModel.currentModelName ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { viewModel.openSettings() }) { Text("Settings") }
                    TextButton(onClick = {
                        chatViewModel.clearAll()
                        viewModel.switchModel()
                    }) { Text("Switch model") }
                }
                s.agents.forEach { agent ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectAgent(agent) },
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                agent.icon,
                                style = MaterialTheme.typography.headlineMedium,
                                modifier = Modifier.padding(end = 16.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(agent.name, style = MaterialTheme.typography.titleMedium)
                                Text(agent.description, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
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

@Composable
private fun ChattingScreen(
    agent: AgentSpec,
    modelName: String?,
    onBackToAgents: () -> Unit,
) {
    val chatViewModel: ChatViewModel = hiltViewModel()
    LaunchedEffect(agent.agentId) {
        chatViewModel.setAgent(agent.agentId, agent.systemPrompt, agent.usesTools)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                agent.icon,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(end = 12.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(agent.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    modelName ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onBackToAgents) { Text("Agents") }
        }

        if (agent.agentId == "my-doc") {
            UserDocumentBar()
        }

        Box(modifier = Modifier.weight(1f)) {
            ChatScreen()
        }
    }
}

@Composable
private fun UserDocumentBar(viewModel: UserDocumentViewModel = hiltViewModel()) {
    val imported by viewModel.imported.collectAsState()
    val error by viewModel.error.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.import(uri)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (imported == null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Pick a PDF, .txt, or .md file to chat with. Your file stays on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { picker.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "text/*")) }) {
                        Text("Pick document")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        imported!!.fileName,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        "${imported!!.charCount} chars",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = {
                    picker.launch(arrayOf("application/pdf", "text/plain", "text/markdown", "text/*"))
                }) { Text("Replace") }
                TextButton(onClick = { viewModel.clear() }) { Text("Remove") }
            }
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
private fun SettingsScreen(
    modelName: String?,
    onClose: () -> Unit,
    mainViewModel: MainViewModel = hiltViewModel(),
    chatViewModel: ChatViewModel = hiltViewModel(),
    userDocViewModel: UserDocumentViewModel = hiltViewModel(),
) {
    val wifiOnly by mainViewModel.wifiOnly.collectAsState()
    val importedDoc by userDocViewModel.imported.collectAsState()
    val modelsBytes = remember(modelName) { mainViewModel.downloadedModelsTotalBytes() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Settings",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text("Done") }
        }

        SettingsSection("Privacy") {
            BulletLine("On-disk conversations are encrypted (AES-256, Keystore-bound)")
            BulletLine("Imported document is encrypted on disk")
            BulletLine("Inference runs on-device — no internet during chat")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { chatViewModel.clearAll() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Wipe all conversations") }
            OutlinedButton(
                onClick = { userDocViewModel.clear() },
                enabled = importedDoc != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (importedDoc != null) "Wipe imported document" else "No imported document") }
        }

        SettingsSection("Downloads") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Only download on Wi-Fi", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Protects your mobile data when fetching multi-GB models.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = wifiOnly, onCheckedChange = { mainViewModel.setWifiOnly(it) })
            }
            Text(
                "Downloaded model files: ${formatBytes(modelsBytes)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = { mainViewModel.wipeAllModelFiles() },
                enabled = modelsBytes > 0,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Delete all downloaded models") }
        }

        SettingsSection("About") {
            Text("PrivateAI Gallery", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Current model: ${modelName ?: "none loaded"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider()
        content()
    }
}

@Composable
private fun BulletLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text("•  ", style = MaterialTheme.typography.bodyMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
