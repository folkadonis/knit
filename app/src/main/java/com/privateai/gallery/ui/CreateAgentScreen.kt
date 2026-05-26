package com.privateai.gallery.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privateai.gallery.agent.AgentSpec
import com.privateai.gallery.ui.theme.KnitTheme
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun CreateAgentScreen(
    editingAgent: AgentSpec?,
    viewModel: MainViewModel,
) {
    val scope = rememberCoroutineScope()
    val isEdit = editingAgent != null
    val agentId = remember { editingAgent?.agentId ?: "custom-${UUID.randomUUID()}" }

    var icon by remember { mutableStateOf(editingAgent?.icon ?: "🤖") }
    var name by remember { mutableStateOf(editingAgent?.name ?: "") }
    var description by remember { mutableStateOf(editingAgent?.description ?: "") }
    var systemPrompt by remember { mutableStateOf(editingAgent?.systemPrompt ?: "") }
    var usesTools by remember { mutableStateOf(editingAgent?.usesTools ?: false) }
    val examples = remember {
        mutableStateListOf<String>().also { list ->
            editingAgent?.examples?.forEach { list.add(it) }
        }
    }

    // Knowledge file state
    var knowledgeFileName by remember { mutableStateOf<String?>(null) }
    var knowledgeText by remember { mutableStateOf<String?>(null) }
    // For edits, show that existing knowledge is already attached
    var existingKnowledgeAttached by remember { mutableStateOf(isEdit && editingAgent?.agentId?.let { id ->
        java.io.File(viewModel.getKnowledgeDir(), "$id.txt").exists()
    } ?: false) }
    var removeExistingKnowledge by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        knowledgeFileName = displayName
        scope.launch {
            knowledgeText = viewModel.readKnowledgeFile(uri)
        }
    }

    val canSave = name.isNotBlank() && systemPrompt.isNotBlank()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = KnitTheme.colors.backgroundApp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Surface(
                color = KnitTheme.colors.surfaceWhite,
                border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { viewModel.backToAgents() }) {
                        Text("Cancel", color = KnitTheme.colors.smoke, style = KnitTheme.typography.body)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (isEdit) "Edit Agent" else "New Agent",
                        style = KnitTheme.typography.h3,
                        color = KnitTheme.colors.ink,
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            val willHaveKnowledge = when {
                                knowledgeText != null -> true
                                removeExistingKnowledge -> false
                                else -> existingKnowledgeAttached
                            }
                            val spec = AgentSpec(
                                agentId = agentId,
                                name = name.trim(),
                                description = description.trim(),
                                icon = icon.trim().ifBlank { "🤖" },
                                systemPrompt = systemPrompt.trim(),
                                hasKnowledge = willHaveKnowledge,
                                usesTools = usesTools,
                                examples = examples.filter { it.isNotBlank() }.map { it.trim() },
                            )
                            val textToSave = when {
                                knowledgeText != null -> knowledgeText
                                removeExistingKnowledge -> null
                                else -> null  // keep existing file on disk untouched
                            }
                            if (removeExistingKnowledge) {
                                java.io.File(viewModel.getKnowledgeDir(), "$agentId.txt").delete()
                                viewModel.knowledgeAugmenter.invalidateCache(agentId)
                            }
                            viewModel.saveAgent(spec, textToSave, isEdit)
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = KnitTheme.colors.brandPrimary,
                            disabledContainerColor = KnitTheme.colors.borderDefault,
                        ),
                        shape = RoundedCornerShape(KnitTheme.radius.md),
                    ) {
                        Text("Save", style = KnitTheme.typography.body, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Form body
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Icon + Name row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = icon,
                        onValueChange = { if (it.length <= 4) icon = it },
                        modifier = Modifier.width(72.dp),
                        singleLine = true,
                        label = { Text("Icon", style = KnitTheme.typography.caption) },
                        textStyle = KnitTheme.typography.body.copy(fontSize = 22.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                        shape = RoundedCornerShape(KnitTheme.radius.md),
                        colors = fieldColors(),
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Name *", style = KnitTheme.typography.caption) },
                        placeholder = { Text("e.g. Research Helper", style = KnitTheme.typography.body, color = KnitTheme.colors.mist) },
                        textStyle = KnitTheme.typography.body,
                        shape = RoundedCornerShape(KnitTheme.radius.md),
                        colors = fieldColors(),
                    )
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Description", style = KnitTheme.typography.caption) },
                    placeholder = { Text("One line shown on the home card", style = KnitTheme.typography.body, color = KnitTheme.colors.mist) },
                    textStyle = KnitTheme.typography.body,
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                    colors = fieldColors(),
                )

                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    label = { Text("System Prompt *", style = KnitTheme.typography.caption) },
                    placeholder = { Text("You are a helpful assistant…", style = KnitTheme.typography.body, color = KnitTheme.colors.mist) },
                    textStyle = KnitTheme.typography.body,
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                    colors = fieldColors(),
                )

                SectionHeader("KNOWLEDGE BASE")

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                    colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
                    border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                    elevation = CardDefaults.cardElevation(0.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Attach a .txt or .md file (Obsidian notes, docs, reference material). The agent will use it to answer questions via BM25 retrieval.",
                            style = KnitTheme.typography.caption,
                            color = KnitTheme.colors.smoke,
                        )
                        when {
                            knowledgeText != null -> {
                                // Newly picked file
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "📎 ${knowledgeFileName ?: "file attached"}",
                                        style = KnitTheme.typography.body,
                                        color = KnitTheme.colors.ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = {
                                        knowledgeText = null
                                        knowledgeFileName = null
                                    }) {
                                        Text("Remove", color = KnitTheme.colors.smoke, style = KnitTheme.typography.caption)
                                    }
                                }
                            }
                            existingKnowledgeAttached && !removeExistingKnowledge -> {
                                // Editing: existing knowledge file on disk
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "📎 Knowledge file attached",
                                        style = KnitTheme.typography.body,
                                        color = KnitTheme.colors.ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { removeExistingKnowledge = true }) {
                                        Text("Remove", color = KnitTheme.colors.smoke, style = KnitTheme.typography.caption)
                                    }
                                }
                                TextButton(
                                    onClick = { filePicker.launch("*/*") },
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                                ) {
                                    Text("Replace file", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
                                }
                            }
                            else -> {
                                TextButton(
                                    onClick = { filePicker.launch("*/*") },
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                                ) {
                                    Text("+ Attach file", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.body)
                                }
                            }
                        }
                    }
                }

                SectionHeader("TOOLS")

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                    colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
                    border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                    elevation = CardDefaults.cardElevation(0.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("On-device tools", style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                                Text(
                                    "Time · Calculator · Unit converter",
                                    style = KnitTheme.typography.caption,
                                    color = KnitTheme.colors.smoke,
                                )
                            }
                            Switch(
                                checked = usesTools,
                                onCheckedChange = { usesTools = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = KnitTheme.colors.surfaceWhite,
                                    checkedTrackColor = KnitTheme.colors.brandPrimary,
                                ),
                            )
                        }
                        if (usesTools) {
                            HorizontalDivider(color = KnitTheme.colors.borderDefault)
                            Text(
                                "Add this to your system prompt so the model knows how to call tools:\n\n" +
                                "When you need a tool, output ONLY a single JSON object:\n" +
                                "{\"tool\":\"calculator\",\"args\":{\"expression\":\"2+2\"}}\n\n" +
                                "Tools: time.now {}, calculator {expression}, unit_converter {value, from, to}",
                                style = KnitTheme.typography.caption.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                                color = KnitTheme.colors.smoke,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }

                SectionHeader("STARTER PROMPTS")

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                    colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
                    border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                    elevation = CardDefaults.cardElevation(0.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Optional — shown as tappable chips on an empty chat.",
                            style = KnitTheme.typography.caption,
                            color = KnitTheme.colors.smoke,
                        )
                        examples.forEachIndexed { i, ex ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = ex,
                                    onValueChange = { examples[i] = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    placeholder = { Text("Example prompt…", style = KnitTheme.typography.caption, color = KnitTheme.colors.mist) },
                                    textStyle = KnitTheme.typography.caption,
                                    shape = RoundedCornerShape(KnitTheme.radius.sm),
                                    colors = fieldColors(),
                                )
                                TextButton(onClick = { examples.removeAt(i) }) {
                                    Text("✕", color = KnitTheme.colors.smoke, style = KnitTheme.typography.caption)
                                }
                            }
                        }
                        if (examples.size < 3) {
                            TextButton(
                                onClick = { examples.add("") },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                            ) {
                                Text("+ Add example", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(label: String) {
    Text(
        label,
        style = KnitTheme.typography.overline,
        color = KnitTheme.colors.smoke,
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = KnitTheme.colors.borderFocused,
    unfocusedBorderColor = KnitTheme.colors.borderEmphasized,
    focusedContainerColor = KnitTheme.colors.surfaceWhite,
    unfocusedContainerColor = KnitTheme.colors.surfaceWhite,
)
