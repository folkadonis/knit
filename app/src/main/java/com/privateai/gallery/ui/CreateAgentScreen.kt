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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privateai.gallery.agent.AgentSpec
import com.privateai.gallery.ui.theme.KnitTheme
import kotlinx.coroutines.launch
import java.util.UUID

private data class AgentTemplate(
    val icon: String,
    val name: String,
    val description: String,
    val systemPrompt: String,
    val usesTools: Boolean = false,
    val examples: List<String> = emptyList(),
)

private val AGENT_TEMPLATES = listOf(
    AgentTemplate(
        icon = "🤖",
        name = "General Assistant",
        description = "Everyday questions, tasks, and conversations",
        systemPrompt = "You are a helpful, friendly assistant. Answer clearly and concisely. If you are unsure about something, say so.",
        examples = listOf("What can you help me with?", "Summarise this in 3 bullet points", "Explain this simply"),
    ),
    AgentTemplate(
        icon = "🔍",
        name = "Research Agent",
        description = "Searches the web, reads pages, summarises findings",
        systemPrompt = "You are a research assistant. When the user asks for information, use your tools to fetch up-to-date data from the web, Wikipedia, and news sources. Always cite where information came from and keep answers factual.",
        usesTools = true,
        examples = listOf("What's the latest news on…", "Research and summarise…", "Find today's weather in…"),
    ),
    AgentTemplate(
        icon = "💻",
        name = "Coding Helper",
        description = "Code review, debugging, and explanations",
        systemPrompt = "You are an expert software engineer. Help the user write, debug, and improve code. Explain your reasoning step by step. Use code blocks for all code. When asked for a visual or interactive example, produce a self-contained HTML/CSS/JS snippet.",
        examples = listOf("Review this code", "Why is this bug happening?", "Rewrite this to be cleaner"),
    ),
    AgentTemplate(
        icon = "✍️",
        name = "Writing Coach",
        description = "Drafting, editing, and improving written content",
        systemPrompt = "You are a skilled writing coach and editor. Help the user draft, refine, and improve their writing. Match the user's desired tone — professional, casual, persuasive, or creative. Give specific, actionable feedback.",
        examples = listOf("Improve this paragraph", "Write a professional email about…", "Make this more concise"),
    ),
)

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
    var speaksReplies by remember { mutableStateOf(editingAgent?.speaksReplies ?: false) }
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
                                speaksReplies = speaksReplies,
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
                // Quick-start templates — only shown when creating a new agent
                if (!isEdit) {
                    SectionHeader("START FROM A TEMPLATE")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AGENT_TEMPLATES.forEach { tmpl ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(KnitTheme.radius.md))
                                    .background(
                                        if (name == tmpl.name) KnitTheme.colors.plum50
                                        else KnitTheme.colors.surfaceWhite
                                    )
                                    .border(
                                        BorderStroke(
                                            if (name == tmpl.name) 1.5.dp else 0.5.dp,
                                            if (name == tmpl.name) KnitTheme.colors.brandPrimary
                                            else KnitTheme.colors.borderDefault,
                                        ),
                                        RoundedCornerShape(KnitTheme.radius.md),
                                    )
                                    .clickable {
                                        icon = tmpl.icon
                                        name = tmpl.name
                                        description = tmpl.description
                                        systemPrompt = tmpl.systemPrompt
                                        usesTools = tmpl.usesTools
                                        examples.clear()
                                        tmpl.examples.forEach { examples.add(it) }
                                    }
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(tmpl.icon, style = KnitTheme.typography.h2)
                                Text(
                                    tmpl.name.split(" ").first(),
                                    style = KnitTheme.typography.caption,
                                    color = KnitTheme.colors.ink,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    SectionHeader("OR FILL IN MANUALLY")
                }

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
                                    "Web · Files · Memory · Calendar · Contacts · Weather · Finance · Maps · News · Research · Translate · Sports · and more",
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
                                "The full tool reference is automatically added to this agent's system prompt — no extra setup needed. The agent can fetch web pages, read/write files, check weather, look up stocks, search Wikipedia, set alarms, search contacts, and more.",
                                style = KnitTheme.typography.caption,
                                color = KnitTheme.colors.smoke,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }

                SectionHeader("SPEECH")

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
                                Text("Talk back (speech mode)", style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                                Text(
                                    "This agent reads each reply aloud with the on-device voice.",
                                    style = KnitTheme.typography.caption,
                                    color = KnitTheme.colors.smoke,
                                )
                            }
                            Switch(
                                checked = speaksReplies,
                                onCheckedChange = { speaksReplies = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = KnitTheme.colors.surfaceWhite,
                                    checkedTrackColor = KnitTheme.colors.brandPrimary,
                                ),
                            )
                        }
                        if (speaksReplies) {
                            HorizontalDivider(color = KnitTheme.colors.borderDefault)
                            Text(
                                "Needs the voice model — download it once in Settings → Voice (Text-to-speech). Without it, replies stay text-only.",
                                style = KnitTheme.typography.caption,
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
