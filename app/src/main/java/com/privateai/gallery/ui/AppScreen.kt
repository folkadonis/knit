package com.privateai.gallery.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.privateai.gallery.model.ModelSpec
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

        is AppState.Ready -> {
            val chatViewModel: ChatViewModel = hiltViewModel()
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        viewModel.currentModelName ?: "Model",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        chatViewModel.clear()
                        viewModel.switchModel()
                    }) {
                        Text("Switch model")
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    ChatScreen()
                }
            }
        }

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
