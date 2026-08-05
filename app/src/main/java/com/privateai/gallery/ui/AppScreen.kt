package com.privateai.gallery.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import com.privateai.gallery.agent.AgentSpec
import com.privateai.gallery.data.ConversationSummary
import com.privateai.gallery.ui.chat.ChatScreen
import com.privateai.gallery.ui.chat.ChatViewModel

@Composable
fun AppScreen(viewModel: MainViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    // Global "send this email?" gate. Sits on top of whatever screen is showing.
    GmailSendConsentOverlay()

    // Edge-swipe / predictive-back routing for our AppState state machine.
    // Without this, the system back gesture just exits the app instead of
    // popping back through Chatting → Tab(Home), AgentDetail → Tab(Home), etc.
    // Enabled only when there's somewhere meaningful to go back to —
    // at Tab(Home) / ChoosingModel / Error / Onboarding we let the system
    // handle it (which exits the app, the expected behaviour for a root screen).
    val canPop = when (state) {
        is AppState.Chatting,
        is AppState.AgentDetail,
        is AppState.CreatingAgent -> true
        is AppState.Tab -> (state as AppState.Tab).current != MainTab.Home
        else -> false
    }
    androidx.activity.compose.BackHandler(enabled = canPop) {
        when (val s = state) {
            is AppState.Chatting -> viewModel.backToAgents()
            is AppState.AgentDetail -> viewModel.backFromAgentDetail()
            is AppState.CreatingAgent -> viewModel.cancelCreatingAgent()
            is AppState.Tab -> if (s.current != MainTab.Home) viewModel.selectTab(MainTab.Home)
            else -> Unit
        }
    }

    when (val s = state) {
        is AppState.CheckingModel -> Centered { LoadingBlock("Checking your model") }
        is AppState.LoadingModel -> Centered { LoadingBlock("Warming up the model") }

        is AppState.Onboarding -> OnboardingScreen(onDone = { viewModel.finishOnboarding() })

        is AppState.ChoosingModel -> ChoosingModelScreen(state = s, viewModel = viewModel)

        is AppState.Downloading -> Centered {
            Column(
                modifier = Modifier.padding(32.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Pulling the model down", style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(
                    progress = { s.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                val downloadedMb = s.downloadedBytes / 1_000_000
                val totalMb = s.totalBytes / 1_000_000
                Text("${s.percent}% • $downloadedMb/$totalMb MB")
            }
        }

        is AppState.Tab -> TabShell(state = s, viewModel = viewModel)

        is AppState.CreatingAgent -> CreateAgentScreen(
            editingAgent = s.editing,
            viewModel = viewModel,
        )

        is AppState.AgentDetail -> AgentDetailScreen(
            agent = s.agent,
            viewModel = viewModel,
        )

        is AppState.Chatting -> ChattingScreen(
            agent = s.agent,
            sessionId = s.sessionId,
            modelName = viewModel.currentModelName,
            onBackToAgents = { viewModel.backToAgents() },
            onNewChat = { viewModel.startNewSession() },
        )

        is AppState.Error -> Centered {
            Column(
                modifier = Modifier.padding(32.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("That didn't work", style = MaterialTheme.typography.titleMedium)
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
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.width(220.dp),
    ) {
        WeaveInLoader(modifier = Modifier.size(100.dp, 130.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Bottom-nav shell. Renders the current tab's body above a [BottomNavBar]
 * that lets the user move between Home / Chats / Settings. Tabs cross-fade
 * for a soft transition.
 */
@Composable
private fun TabShell(state: AppState.Tab, viewModel: MainViewModel) {
    Column(modifier = Modifier.fillMaxSize()) {
        androidx.compose.animation.Crossfade(
            targetState = state.current,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "tab-crossfade",
        ) { tab ->
            when (tab) {
                MainTab.Home -> HomeTab(
                    modelName = viewModel.currentModelName,
                    onAgentClick = { viewModel.selectAgent(it) },
                    onAgentLongClick = { viewModel.showAgentDetail(it) },
                    onSwitchModel = { viewModel.switchModel() },
                )
                MainTab.Chats -> ChatsTab(viewModel = viewModel)
                MainTab.Settings -> SettingsScreen(
                    modelName = viewModel.currentModelName,
                    onClose = null, // No close — tab is its own surface
                )
            }
        }
        BottomNavBar(
            current = state.current,
            onSelect = { viewModel.selectTab(it) },
        )
    }
}

@Composable
private fun BottomNavBar(current: MainTab, onSelect: (MainTab) -> Unit) {
    Surface(
        color = KnitTheme.colors.surfaceWhite,
        border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BottomNavItem("🏠", "Home", current == MainTab.Home) { onSelect(MainTab.Home) }
            BottomNavItem("💬", "Chats", current == MainTab.Chats) { onSelect(MainTab.Chats) }
            BottomNavItem("⚙️", "Settings", current == MainTab.Settings) { onSelect(MainTab.Settings) }
        }
    }
}

@Composable
private fun BottomNavItem(icon: String, label: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) KnitTheme.colors.brandPrimary else KnitTheme.colors.smoke
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 4.dp),
    ) {
        Box(
            modifier = if (selected) Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(KnitTheme.colors.plum50)
                .padding(horizontal = 16.dp, vertical = 2.dp)
            else Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        ) {
            Text(icon, style = KnitTheme.typography.body)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = KnitTheme.typography.caption.copy(
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                else androidx.compose.ui.text.font.FontWeight.Normal,
            ),
            color = color,
        )
    }
}

/**
 * Home tab: greeting, model card, briefing, then the user's agent gallery.
 * A "+" FAB at the bottom right opens the agent creation screen.
 */
@Composable
private fun HomeTab(
    modelName: String?,
    onAgentClick: (AgentSpec) -> Unit,
    onAgentLongClick: (AgentSpec) -> Unit = {},
    onSwitchModel: () -> Unit,
    mainViewModel: MainViewModel = hiltViewModel(),
) {
    val briefing by mainViewModel.briefing.collectAsState()
    val agents by mainViewModel.agents.collectAsState()
    val favorites by mainViewModel.favoriteAgentIds.collectAsState()
    val sorted = remember(agents, favorites) {
        agents.sortedByDescending { it.agentId in favorites }
    }

    // Long-press action dialog state
    var actionTarget by remember { mutableStateOf<AgentSpec?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("WOVEN IN", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
            Spacer(Modifier.height(4.dp))
            Text("What needs you today?", style = KnitTheme.typography.h1, color = KnitTheme.colors.ink)
            Spacer(Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(KnitTheme.radius.lg),
                colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.plum50),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                border = BorderStroke(0.dp, KnitTheme.colors.plum50),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(KnitTheme.colors.brandAccent),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ON THIS DEVICE", style = KnitTheme.typography.overline, color = KnitTheme.colors.plum700)
                        Text(modelName ?: "no model loaded", style = KnitTheme.typography.h3, color = KnitTheme.colors.plum900)
                    }
                    TextButton(onClick = onSwitchModel) {
                        Text("Switch", color = KnitTheme.colors.plum900, style = KnitTheme.typography.caption)
                    }
                }
            }

            BriefingCard(
                briefing = briefing,
                onResume = { briefing.mostRecent?.let { mainViewModel.openChat(it) } },
                onSeeAll = { mainViewModel.selectTab(MainTab.Chats) },
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("YOUR AGENTS", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = { mainViewModel.startCreatingAgent() },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("+ New", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
                }
            }

            if (agents.isEmpty()) {
                Spacer(Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(KnitTheme.radius.lg),
                    colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
                    border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                    elevation = CardDefaults.cardElevation(0.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("No agents yet", style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)
                        Text(
                            "Tap \"+ New\" to create your first agent. Give it a name, a system prompt, and optionally attach a knowledge file or enable tools.",
                            style = KnitTheme.typography.body,
                            color = KnitTheme.colors.smoke,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { mainViewModel.startCreatingAgent() },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = KnitTheme.colors.brandPrimary),
                            shape = RoundedCornerShape(KnitTheme.radius.md),
                        ) {
                            Text("Create agent", style = KnitTheme.typography.body)
                        }
                    }
                }
            } else {
                sorted.forEach { agent ->
                    AgentCard(
                        agent = agent,
                        isFavorite = agent.agentId in favorites,
                        onClick = { onAgentClick(agent) },
                        onLongClick = { actionTarget = agent },
                        onDetailClick = { onAgentLongClick(agent) },
                    )
                }
            }

            Spacer(Modifier.height(80.dp))
        }

        // FAB — bottom right
        androidx.compose.material3.FloatingActionButton(
            onClick = { mainViewModel.startCreatingAgent() },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            containerColor = KnitTheme.colors.brandPrimary,
            contentColor = KnitTheme.colors.cream,
            shape = RoundedCornerShape(KnitTheme.radius.md),
        ) {
            Text("+", style = KnitTheme.typography.h2)
        }
    }

    // Long-press actions dialog
    actionTarget?.let { target ->
        val isFav = target.agentId in favorites
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            title = { Text(target.name, style = KnitTheme.typography.h3) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            onAgentLongClick(target)
                            actionTarget = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("ⓘ View details", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.body)
                    }
                    TextButton(
                        onClick = {
                            mainViewModel.toggleFavoriteAgent(target.agentId)
                            actionTarget = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (isFav) "★ Unfavorite" else "☆ Favorite",
                            color = KnitTheme.colors.brandAccent,
                            style = KnitTheme.typography.body,
                        )
                    }
                    TextButton(
                        onClick = {
                            mainViewModel.startEditingAgent(target)
                            actionTarget = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("✎ Edit", color = KnitTheme.colors.ink, style = KnitTheme.typography.body)
                    }
                    TextButton(
                        onClick = {
                            showDeleteConfirm = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Delete", color = androidx.compose.ui.graphics.Color(0xFFB00020), style = KnitTheme.typography.body)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { actionTarget = null }) {
                    Text("Cancel", color = KnitTheme.colors.smoke)
                }
            },
        )
    }

    // Delete confirmation
    if (showDeleteConfirm) {
        val target = actionTarget
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete agent?", style = KnitTheme.typography.h3) },
            text = {
                Text(
                    "\"${target?.name}\" and its knowledge file will be removed. Past chats remain in the Chats tab.",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.smoke,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        target?.let { mainViewModel.deleteAgent(it.agentId) }
                        showDeleteConfirm = false
                        actionTarget = null
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = androidx.compose.ui.graphics.Color(0xFFB00020),
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = KnitTheme.colors.smoke)
                }
            },
        )
    }
}

/**
 * Plum 900 hero card per spec — sits between the greeting and the agent
 * gallery. Surfaces the loaded session count, agents-used count, and the
 * most-recent thread. Tapping [onResume] opens that thread; tapping
 * [onSeeAll] jumps to the Chats tab. Empty-state copy guides first-launch
 * users toward picking an agent.
 */
@Composable
private fun BriefingCard(
    briefing: MainViewModel.Briefing,
    onResume: () -> Unit,
    onSeeAll: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(KnitTheme.radius.lg),
        colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.plum900),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            Text(
                "BRIEFING",
                style = KnitTheme.typography.overline,
                color = KnitTheme.colors.peach500,
            )
            Spacer(Modifier.height(6.dp))
            if (briefing.totalChats == 0) {
                Text(
                    "Nothing knitted yet.",
                    style = KnitTheme.typography.h3,
                    color = KnitTheme.colors.cream,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Pick an agent below to start your first session.",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.plum200,
                )
            } else {
                val agentsLabel = if (briefing.agentsUsed == 1) "agent" else "agents"
                val chatsLabel = if (briefing.totalChats == 1) "session" else "sessions"
                Text(
                    "${briefing.totalChats} $chatsLabel across ${briefing.agentsUsed} $agentsLabel.",
                    style = KnitTheme.typography.h3,
                    color = KnitTheme.colors.cream,
                )
                briefing.mostRecent?.let { recent ->
                    val title = recent.title ?: briefing.mostRecentAgentName ?: "Recent chat"
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Last: $title · ${relativeTime(recent.updatedAt)}",
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.plum200,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (briefing.mostRecent != null) {
                        TextButton(
                            onClick = onResume,
                            contentPadding = PaddingValues(horizontal = 0.dp),
                        ) {
                            Text(
                                "Resume →",
                                color = KnitTheme.colors.peach500,
                                style = KnitTheme.typography.body,
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                    }
                    TextButton(
                        onClick = onSeeAll,
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(
                            "See all",
                            color = KnitTheme.colors.plum200,
                            style = KnitTheme.typography.body,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Chats tab: list every persisted conversation, most-recent first. Each row
 * shows the agent + a snippet from the last assistant turn. Tap to open the
 * chat. Empty state nudges towards Home if nothing's been chatted yet.
 */
@Composable
private fun ChatsTab(viewModel: MainViewModel, userDocViewModel: UserDocumentViewModel = hiltViewModel()) {
    val chats by viewModel.chats.collectAsState()
    val library by userDocViewModel.library.collectAsState()
    LaunchedEffect(Unit) { viewModel.refreshChats() }

    // Long-press action states.
    var actionTarget by remember { mutableStateOf<ConversationSummary?>(null) }
    var pendingDelete by remember { mutableStateOf<ConversationSummary?>(null) }
    var pendingRename by remember { mutableStateOf<ConversationSummary?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }

    // Surface-level filter: title, last message snippet, and agent name. No
    // full-text-of-every-turn search — that would require loading each
    // session's turns from the DB on every keystroke. Surface is enough to
    // find the right chat by what it was about.
    val filtered = remember(chats, query) {
        val q = query.trim()
        if (q.isBlank()) chats
        else chats.filter { c ->
            c.title?.contains(q, ignoreCase = true) == true ||
                c.lastMessage?.contains(q, ignoreCase = true) == true ||
                viewModel.agentById(c.agentId)?.name?.contains(q, ignoreCase = true) == true
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("CONVERSATIONS", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
        Spacer(Modifier.height(4.dp))
        Text("Chats", style = KnitTheme.typography.h1, color = KnitTheme.colors.ink)

        if (chats.isNotEmpty()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = {
                    Text("Search chats", style = KnitTheme.typography.body, color = KnitTheme.colors.mist)
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        TextButton(
                            onClick = { query = "" },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("✕", style = KnitTheme.typography.body, color = KnitTheme.colors.smoke)
                        }
                    }
                } else null,
                textStyle = KnitTheme.typography.body,
                shape = RoundedCornerShape(KnitTheme.radius.md),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KnitTheme.colors.borderFocused,
                    unfocusedBorderColor = KnitTheme.colors.borderEmphasized,
                    focusedContainerColor = KnitTheme.colors.surfaceWhite,
                    unfocusedContainerColor = KnitTheme.colors.surfaceWhite,
                ),
            )
        }

        if (chats.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                "No chats yet. Pick an agent on Home to start one.",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.smoke,
            )
        } else if (filtered.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                "No chats match \"${query.trim()}\".",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.smoke,
            )
        } else {
            filtered.forEach { summary ->
                val agent = viewModel.agentById(summary.agentId)
                if (agent != null) {
                    val subtitle = subtitleFor(agent, summary, library)
                    ChatRow(
                        agent = agent,
                        summary = summary,
                        subtitle = subtitle,
                        onClick = { viewModel.openChat(summary) },
                        onLongPress = { actionTarget = summary },
                    )
                }
            }
        }

        // Action picker (long-press)
        actionTarget?.let { summary ->
            val agent = viewModel.agentById(summary.agentId)
            AlertDialog(
                onDismissRequest = { actionTarget = null },
                title = { Text(summary.title ?: agent?.name ?: "Chat", style = KnitTheme.typography.h3) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                renameInput = summary.title ?: ""
                                pendingRename = summary
                                actionTarget = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("✎ Rename", color = KnitTheme.colors.ink, style = KnitTheme.typography.body)
                        }
                        TextButton(
                            onClick = {
                                pendingDelete = summary
                                actionTarget = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Delete", color = androidx.compose.ui.graphics.Color(0xFFB00020), style = KnitTheme.typography.body)
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { actionTarget = null }) { Text("Cancel", color = KnitTheme.colors.smoke) }
                },
                containerColor = KnitTheme.colors.surfaceWhite,
            )
        }

        // Rename dialog
        pendingRename?.let { summary ->
            AlertDialog(
                onDismissRequest = { pendingRename = null },
                title = { Text("Rename chat", style = KnitTheme.typography.h3) },
                text = {
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = KnitTheme.typography.body,
                        shape = RoundedCornerShape(KnitTheme.radius.md),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KnitTheme.colors.borderFocused,
                            unfocusedBorderColor = KnitTheme.colors.borderEmphasized,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.renameConversation(summary, renameInput)
                            pendingRename = null
                        },
                        enabled = renameInput.isNotBlank(),
                    ) { Text("Save", color = KnitTheme.colors.brandPrimary) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRename = null }) { Text("Cancel", color = KnitTheme.colors.smoke) }
                },
                containerColor = KnitTheme.colors.surfaceWhite,
            )
        }

        // Delete confirm
        pendingDelete?.let { summary ->
            val agent = viewModel.agentById(summary.agentId)
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("Remove this chat?", style = KnitTheme.typography.h3) },
                text = {
                    Text(
                        "${summary.turnCount} turns with ${agent?.name ?: summary.agentId} will be removed. This can't be undone.",
                        style = KnitTheme.typography.body,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.deleteConversation(summary)
                        pendingDelete = null
                    }) { Text("Remove", color = androidx.compose.ui.graphics.Color(0xFFB00020)) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) {
                        Text("Cancel", color = KnitTheme.colors.smoke)
                    }
                },
                containerColor = KnitTheme.colors.surfaceWhite,
            )
        }
    }
}

/** Builds the chat-row subtitle. For the BYO doc agent the row's contextKey
 *  is the active document id at the time — look it up in the library so the
 *  user can tell which doc that chat is about. */
private fun subtitleFor(
    agent: AgentSpec,
    summary: ConversationSummary,
    library: com.privateai.gallery.rag.UserDocumentStore.Library,
): String? {
    if (agent.agentId == "my-doc") {
        val doc = library.documents.firstOrNull { it.id == summary.contextKey }
        if (doc != null) return "📄 ${doc.fileName}"
        // Orphan thread — the doc was removed. Mark it so users notice.
        if (summary.contextKey.isNotEmpty()) return "📄 (document removed)"
    }
    return null
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(
    agent: AgentSpec,
    summary: ConversationSummary,
    subtitle: String?,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
        shape = RoundedCornerShape(KnitTheme.radius.lg),
        colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
    ) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgentIcon(agentId = agent.agentId, emoji = agent.icon, boxSize = 36.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Title takes the headline if set, else the agent name.
                    Text(
                        summary.title ?: agent.name,
                        style = KnitTheme.typography.h3,
                        color = KnitTheme.colors.ink,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        relativeTime(summary.updatedAt),
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.smoke,
                    )
                }
                // Show the agent name as subtitle when a title hijacked the
                // headline — so the user can still tell which agent it was.
                if (summary.title != null) {
                    Text(
                        agent.name,
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.smoke,
                    )
                }
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.plum700,
                        maxLines = 1,
                    )
                }
                Text(
                    summary.lastMessage?.take(80)?.replace("\n", " ") ?: "no messages yet",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The headline block in the chat top bar: title (when set) above agent + model.
 * Long-press anywhere on the block to rename the session.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatHeadlineBlock(
    title: String?,
    agentName: String,
    modelName: String?,
    onRename: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val headline = title ?: agentName
    Column(
        modifier = modifier.combinedClickable(
            onClick = {},
            onLongClick = onRename,
        ),
    ) {
        Text(headline, style = KnitTheme.typography.h3, color = KnitTheme.colors.ink, maxLines = 1)
        Text(
            listOfNotNull(
                if (title != null) agentName else null,
                modelName,
            ).joinToString(" · "),
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
            maxLines = 1,
        )
    }
}

@Composable
private fun RenameSessionDialog(
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename this chat", style = KnitTheme.typography.h3) },
        text = {
            Column {
                Text(
                    "Long-press the chat title any time to rename.",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(60) },
                    singleLine = true,
                    placeholder = {
                        Text("Title", style = KnitTheme.typography.body, color = KnitTheme.colors.mist)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(text) },
                enabled = text.trim().isNotEmpty(),
            ) {
                Text("Save", color = KnitTheme.colors.brandPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = KnitTheme.colors.smoke)
            }
        },
        containerColor = KnitTheme.colors.surfaceWhite,
    )
}

/**
 * Spec'd agent gallery card: warm-white surface, hairline Linen border,
 * agent icon in a Plum-50 rounded square on the left, name + description
 * to its right.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun AgentCard(
    agent: AgentSpec,
    isFavorite: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onDetailClick: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "Agent options",
            ),
        shape = RoundedCornerShape(KnitTheme.radius.lg),
        colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.surfaceWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgentIcon(
                agentId = agent.agentId,
                emoji = agent.icon,
                boxSize = 44.dp,
                iconSize = 24.dp,
                textStyle = KnitTheme.typography.h2,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        agent.name,
                        style = KnitTheme.typography.h3,
                        color = KnitTheme.colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    if (isFavorite) {
                        Text("★", style = KnitTheme.typography.body, color = KnitTheme.colors.brandAccent)
                    }
                }
                if (agent.description.isNotBlank()) {
                    Text(agent.description, style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                }
                val hasBadges = agent.usesTools || agent.hasKnowledge || agent.knowledgeFile != null
                if (hasBadges) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (agent.usesTools) AgentBadge("🔧 Tools")
                        if (agent.hasKnowledge || agent.knowledgeFile != null) AgentBadge("📎 KB")
                    }
                }
            }
            // Detail chevron — gives a tap target that doesn't trigger the primary
            // "start chat" action. 48dp to meet minimum touch-target size.
            if (onDetailClick != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDetailClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("›", style = KnitTheme.typography.h2, color = KnitTheme.colors.smoke)
                }
            }
        }
    }
}

@Composable
private fun AgentBadge(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(KnitTheme.colors.plum50)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(label, style = KnitTheme.typography.caption, color = KnitTheme.colors.plum700)
    }
}

@Composable
private fun ChattingScreen(
    agent: AgentSpec,
    sessionId: String,
    modelName: String?,
    onBackToAgents: () -> Unit,
    onNewChat: () -> Unit,
    mainViewModel: MainViewModel = hiltViewModel(),
) {
    val chatViewModel: ChatViewModel = hiltViewModel()
    val chatUi by chatViewModel.uiState.collectAsState()
    // For the BYO doc agent, each imported document is its own conversation
    // pool (per-session within each doc). Other agents get a single
    // contextKey ("") with one session-per-thread.
    val context: String = if (agent.agentId == "my-doc") {
        val userDocViewModel: UserDocumentViewModel = hiltViewModel()
        val library by userDocViewModel.library.collectAsState()
        library.activeId ?: ""
    } else ""
    // Resolve the session: empty sessionId from selectAgent → resume the most
    // recent session for this (agent, context), or start fresh.
    LaunchedEffect(agent.agentId, context, sessionId) {
        val resolved = if (sessionId.isEmpty()) {
            mainViewModel.resumeSessionId(agent.agentId, context)
        } else sessionId
        chatViewModel.setAgent(
            agentId = agent.agentId,
            systemPrompt = agent.systemPrompt,
            usesTools = agent.usesTools,
            skipGlobalToolAddendum = agent.skipGlobalToolAddendum,
            speaksReplies = agent.speaksReplies,
            toolScope = agent.toolScope,
            context = context,
            sessionId = resolved,
        )
    }
    var renaming by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    val cloudVm: CloudToolsViewModel = hiltViewModel()
    val cloudOn by cloudVm.enabled.collectAsState()
    val webOn by chatViewModel.webSearchOn.collectAsState()
    val webActive = cloudOn && webOn
    val ctx = androidx.compose.ui.platform.LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        // Top bar
        Surface(
            color = KnitTheme.colors.surfaceWhite,
            border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Back button — full 48dp touch target
                IconButton(onClick = onBackToAgents) {
                    Text("←", style = KnitTheme.typography.h2, color = KnitTheme.colors.brandPrimary)
                }
                // Agent avatar
                AgentIcon(
                    agentId = agent.agentId,
                    emoji = agent.icon,
                    boxSize = 32.dp,
                    iconSize = 18.dp,
                    textStyle = KnitTheme.typography.body,
                )
                Spacer(Modifier.width(8.dp))
                // Headline (long-press to rename)
                ChatHeadlineBlock(
                    title = chatUi.title,
                    agentName = agent.name,
                    modelName = modelName,
                    onRename = { renaming = true },
                    modifier = Modifier.weight(1f),
                )
                // Web search toggle — icon-only, highlighted when active
                if (cloudOn) {
                    IconButton(
                        onClick = { chatViewModel.setWebSearch(!webOn) },
                    ) {
                        Box(
                            modifier = if (webActive) Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(KnitTheme.colors.peach700)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                            else Modifier,
                        ) {
                            Text(
                                "🌐",
                                style = KnitTheme.typography.body,
                            )
                        }
                    }
                }
                // Overflow menu — New chat + Share
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Text("⋮", style = KnitTheme.typography.h2, color = KnitTheme.colors.smoke)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("New chat", style = KnitTheme.typography.body) },
                            onClick = { menuExpanded = false; onNewChat() },
                        )
                        DropdownMenuItem(
                            text = { Text("Share", style = KnitTheme.typography.body) },
                            onClick = {
                                menuExpanded = false
                                val md = chatViewModel.shareableMarkdown(agent.name)
                                if (md.isBlank()) {
                                    android.widget.Toast.makeText(ctx, "Nothing to share yet", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, md)
                                        putExtra(android.content.Intent.EXTRA_SUBJECT, chatUi.title ?: "Chat with ${agent.name}")
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    ctx.startActivity(android.content.Intent.createChooser(send, "Share chat"))
                                }
                            },
                        )
                        if (cloudOn) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (webActive) "🌐 Web search: ON" else "🌐 Web search: OFF",
                                        style = KnitTheme.typography.body,
                                        color = if (webActive) KnitTheme.colors.peach700 else KnitTheme.colors.smoke,
                                    )
                                },
                                onClick = { menuExpanded = false; chatViewModel.setWebSearch(!webOn) },
                            )
                        }
                    }
                }
            }
        }

        if (renaming) {
            RenameSessionDialog(
                initial = chatUi.title ?: "",
                onSave = { newTitle ->
                    chatViewModel.updateTitle(newTitle)
                    renaming = false
                },
                onDismiss = { renaming = false },
            )
        }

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
                        "Pick a PDF, image, or text file. Scanned pages and photos are OCR'd on the device — nothing leaves it.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { picker.launch(acceptedTypes) },
                        enabled = !isImporting,
                    ) {
                        Text("Pick a file")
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
    var pendingRemoval by remember { mutableStateOf<com.privateai.gallery.model.ModelSpec?>(null) }

    // GGUF files have no registered MIME type, so we open the picker on "*/*"
    // rather than a specific filter (which would hide them). The ViewModel
    // copies the bytes into private storage and auto-loads via llama.cpp.
    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: android.net.Uri? ->
        if (uri != null) viewModel.sideloadModel(uri)
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader(overline = "ON THIS DEVICE", title = "Pick a model")
        // Shown when we bounced back here because a model failed to load.
        state.errorMessage?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(KnitTheme.radius.md),
                colors = CardDefaults.cardColors(containerColor = KnitTheme.colors.dangerBg),
                elevation = CardDefaults.cardElevation(0.dp),
            ) {
                Text(
                    msg,
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.danger,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        // Group the catalog by the engine each model runs on, so it's clear
        // where each runs: remote (laptop) vs GPU (LiteRT-LM) vs CPU (llama.cpp).
        // Downloaded models sort to the top within each group.
        fun backendOf(spec: com.privateai.gallery.model.ModelSpec): String = when {
            spec.format == "remote" -> "remote"
            spec.format.lowercase() in setOf("task", "litertlm") -> "litert"
            else -> "gguf"
        }
        val byBackend = state.models.groupBy { backendOf(it) }
        listOf(
            "remote" to "Remote · your laptop",
            "litert" to "LiteRT-LM · GPU",
            "gguf" to "llama.cpp · GGUF (CPU)",
        ).forEach { (key, label) ->
            val group = byBackend[key].orEmpty()
                .sortedByDescending { it.modelId in state.downloadedIds }
            if (group.isNotEmpty()) {
                Text(
                    label,
                    style = KnitTheme.typography.overline,
                    color = KnitTheme.colors.smoke,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
                group.forEach { spec ->
                    ModelCard(
                        spec = spec,
                        isDownloaded = spec.modelId in state.downloadedIds,
                        onSelect = { viewModel.selectModel(spec) },
                        onRequestRemove = { pendingRemoval = spec },
                    )
                }
            }
        }

        pendingRemoval?.let { spec ->
            AlertDialog(
                onDismissRequest = { pendingRemoval = null },
                title = { Text("Remove this model?", style = KnitTheme.typography.h3) },
                text = {
                    val sizeMb = spec.fileSizeBytes / 1_000_000
                    Text(
                        if (spec.modelId.startsWith("sideloaded-")) {
                            "${spec.displayName} ($sizeMb MB) will be removed from this device. You'll need to sideload it again to use it."
                        } else {
                            "${spec.displayName} ($sizeMb MB) will be removed. You can re-download it any time."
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
                    "Upload a GGUF model",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.ink,
                )
                Text(
                    "Already have a .gguf file on your phone? Load it directly — it runs on the llama.cpp engine, same as the catalog GGUF models. The file is copied into Knit's private storage and never leaves your device.",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
                Spacer(Modifier.height(4.dp))
                KnitOutlinedButton(
                    onClick = { ggufPicker.launch("*/*") },
                    label = "Choose a .gguf file",
                )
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
    val isRemote = spec.format == "remote"
    // Remote is managed in Settings, not removed as a file here.
    val canRemove = (isDownloaded || isSideloaded) && !isRemote
    val sizeMb = spec.fileSizeBytes / 1_000_000
    val subtitle = when {
        isRemote -> "Remote · ${spec.family} · runs on your laptop"
        isSideloaded -> "Sideloaded · $sizeMb MB · ${spec.family}"
        else -> "${spec.parametersB}B · $sizeMb MB · ${spec.license}"
    }
    val statusLabel = when {
        isRemote -> "Laptop"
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
            "Reading the file"
        is com.privateai.gallery.rag.UserDocumentStore.ImportProgress.OcrImage ->
            "Reading text from the image"
        is com.privateai.gallery.rag.UserDocumentStore.ImportProgress.OcrPage ->
            "Reading page ${progress.page} of ${progress.totalPages}"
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
    onClose: (() -> Unit)?,
    mainViewModel: MainViewModel = hiltViewModel(),
    chatViewModel: ChatViewModel = hiltViewModel(),
    userDocViewModel: UserDocumentViewModel = hiltViewModel(),
    cloudVm: CloudToolsViewModel = hiltViewModel(),
) {
    val wifiOnly by mainViewModel.wifiOnly.collectAsState()
    val library by userDocViewModel.library.collectAsState()
    val hasDocs = library.documents.isNotEmpty()
    val modelsBytes = remember(modelName) { mainViewModel.downloadedModelsTotalBytes() }
    val cloudOn by cloudVm.enabled.collectAsState()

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
            if (onClose != null) {
                TextButton(onClick = onClose) {
                    Text("Done", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
                }
            }
        }

        SettingsSection("Privacy") {
            BulletLine("Chats are encrypted on disk (AES-256, Keystore-bound)")
            BulletLine("Imported documents are encrypted on disk too")
            if (cloudOn) {
                BulletLine(
                    "Replies are generated on this device. Cloud tools is on — when an agent calls web_search, the query goes to your SearXNG endpoint.",
                    accent = KnitTheme.colors.peach700,
                )
            } else {
                BulletLine("Replies are generated on this device — no network during chat")
            }
            BulletLine(
                "Voice input uses your phone's speech recognizer — not Knit. " +
                    "On most phones that means audio is sent to Google's servers " +
                    "unless you've installed on-device speech in system settings.",
            )
            Spacer(Modifier.height(8.dp))
            KnitOutlinedButton(
                onClick = { chatViewModel.clearAll() },
                label = "Clear all chats",
            )
            KnitOutlinedButton(
                onClick = { userDocViewModel.clear() },
                enabled = hasDocs,
                label = if (hasDocs) "Remove all documents (${library.documents.size})" else "No documents imported",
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
                "On disk: ${formatBytes(modelsBytes)} of model weights",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.ink,
            )
            KnitOutlinedButton(
                onClick = { mainViewModel.wipeAllModelFiles() },
                enabled = modelsBytes > 0,
                label = "Remove all model files",
            )
        }

        GenerationSection()

        RemoteModelSection()

        CloudToolsSection()

        GmailConnectSection()

        McpSection()

        VoiceSection()

        DebugSection()

        // Agents management section
        val agentList by mainViewModel.agents.collectAsState()
        SettingsSection("Agents") {
            val toolCount = agentList.count { it.usesTools }
            val kbCount = agentList.count { it.hasKnowledge || it.knowledgeFile != null }
            Text(
                "${agentList.size} agent${if (agentList.size == 1) "" else "s"}" +
                    if (toolCount > 0 || kbCount > 0)
                        " · $toolCount with tools · $kbCount with knowledge"
                    else "",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.ink,
            )
            KnitOutlinedButton(
                onClick = { mainViewModel.selectTab(MainTab.Home) },
                label = "Manage agents →",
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

/** Cloud tools section: opt-in toggle + SearXNG URL field. Loud about what
 *  it means for the privacy story. */
@Composable
private fun CloudToolsSection(vm: CloudToolsViewModel = hiltViewModel()) {
    val enabled by vm.enabled.collectAsState()
    val url by vm.searxngUrl.collectAsState()
    var urlInput by remember(url) { mutableStateOf(url) }
    val usingDefault = url == com.privateai.gallery.tools.CloudToolsConfig.DEFAULT_URL && !vm.hasCustomUrl()

    SettingsSection("Cloud tools") {
        Text(
            "Off by default. When on, agents can reach the internet via a SearXNG search endpoint. Replies will no longer be fully on-device.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Enable cloud tools",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.ink,
                )
                Text(
                    if (enabled) "On — agents can call web_search" else "Off — replies stay on-device",
                    style = KnitTheme.typography.caption,
                    color = if (enabled) KnitTheme.colors.peach700 else KnitTheme.colors.smoke,
                )
            }
            Switch(checked = enabled, onCheckedChange = { vm.setEnabled(it) })
        }
        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            singleLine = true,
            enabled = enabled,
            label = { Text("SearXNG URL", style = KnitTheme.typography.caption) },
            placeholder = {
                Text(
                    "https://your-searxng.example.com",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.mist,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            if (usingDefault)
                "Using a public default instance. It works out of the box, but your queries pass through a third party. For full privacy, paste your own self-hosted SearXNG URL."
            else
                "Using your endpoint. Clear the field and save to fall back to the public default.",
            style = KnitTheme.typography.caption,
            color = if (usingDefault) KnitTheme.colors.peach700 else KnitTheme.colors.smoke,
        )
        KnitOutlinedButton(
            onClick = { vm.setSearxngUrl(urlInput) },
            enabled = enabled && urlInput.trim().trimEnd('/') != url,
            label = "Save endpoint",
        )
    }
}

/** Debug section — reliability-layer intervention counters, collapsed by
 *  default. Lets you watch how often each safeguard fires across a session. */
@Composable
private fun DebugSection() {
    val vm: DebugViewModel = hiltViewModel()
    val counters by vm.counters.collectAsState()
    val accelerator by vm.accelerator.collectAsState()
    var expanded by remember { mutableStateOf(false) }

    SettingsSection("Debug") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Reliability telemetry", style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                Text(
                    "How often each safeguard fired this session",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
            }
            Switch(checked = expanded, onCheckedChange = {
                expanded = it
                if (it) vm.refresh()
            })
        }

        if (expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Inference accelerator", style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                    Text(
                        "Where the loaded model runs. A LiteRT model on CPU means it fell back — much slower; try a GPU-friendly quant.",
                        style = KnitTheme.typography.caption,
                        color = KnitTheme.colors.smoke,
                    )
                }
                Text(
                    accelerator.ifBlank { "none" },
                    style = KnitTheme.typography.body,
                    color = if (accelerator.startsWith("CPU")) MaterialTheme.colorScheme.error else KnitTheme.colors.plum900,
                )
            }
            DebugViewModel.LABELS.forEach { (key, label, meaning) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                        Text(meaning, style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                    }
                    Text(
                        "${counters[key] ?: 0}",
                        style = KnitTheme.typography.body,
                        color = KnitTheme.colors.plum900,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KnitOutlinedButton(onClick = { vm.refresh() }, label = "Refresh", modifier = Modifier.weight(1f))
                KnitOutlinedButton(onClick = { vm.reset() }, label = "Reset counters", modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Gmail OAuth section — user pastes their own OAuth Client ID, then connects. */
@Composable
private fun GmailConnectSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val vm: GmailConnectViewModel = hiltViewModel()
    val email by vm.connectedEmail.collectAsState()
    val savedClientId by vm.clientId.collectAsState()
    var clientIdInput by remember(savedClientId) { mutableStateOf(savedClientId) }
    val hasClientId = savedClientId.isNotEmpty()

    SettingsSection("Gmail (Email Triage)") {
        Text(
            "Lets the Email Triage agent read your inbox, label priorities, and draft replies. " +
                "Sending always pops a confirmation dialog — you tap to send. " +
                "Uses your own Google Cloud OAuth client so quota and credentials stay yours.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )

        OutlinedTextField(
            value = clientIdInput,
            onValueChange = { clientIdInput = it },
            singleLine = true,
            label = { Text("OAuth Client ID", style = KnitTheme.typography.caption) },
            placeholder = {
                Text(
                    "123456789-abc.apps.googleusercontent.com",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.mist,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KnitOutlinedButton(
                onClick = { vm.saveClientId(clientIdInput) },
                enabled = clientIdInput.trim() != savedClientId && clientIdInput.trim().isNotEmpty(),
                label = "Save Client ID",
                modifier = Modifier.weight(1f),
            )
            if (hasClientId) {
                KnitOutlinedButton(
                    onClick = { vm.clearClientId() },
                    label = "Forget",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Text(
            "Setup (one time):\n" +
                "1. console.cloud.google.com → APIs & Services → Credentials\n" +
                "2. Create credentials → OAuth client ID → Application type: Android (or Desktop)\n" +
                "3. APIs & Services → Library → enable Gmail API\n" +
                "4. OAuth consent screen → add scopes: gmail.readonly, gmail.modify, gmail.send → add yourself as Test user\n" +
                "5. Paste the Client ID above → Save → Connect.\n" +
                "Note: this build's redirect is fixed to one Google project. To use a different project, the app's redirect scheme must be rebuilt to match — contact the developer.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )

        if (email != null) {
            Text(
                "Connected as $email",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.plum900,
            )
            KnitOutlinedButton(
                onClick = { vm.disconnect() },
                label = "Disconnect Gmail",
            )
        } else {
            Text(
                "Not connected.",
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.smoke,
            )
            KnitOutlinedButton(
                onClick = {
                    try {
                        val intent = android.content.Intent(
                            ctx, com.privateai.gallery.gmail.ConnectGmailActivity::class.java,
                        )
                        ctx.startActivity(intent)
                    } catch (t: Throwable) {
                        android.widget.Toast.makeText(
                            ctx,
                            "Can't open sign-in: ${t.javaClass.simpleName}",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                },
                enabled = hasClientId,
                label = if (hasClientId) "Connect Gmail" else "Save a Client ID first",
            )
        }
    }
}

/** Connections (MCP) — opt-in remote MCP servers whose tools merge into the
 *  registry. Clearly labelled: calls to these tools leave the phone. */
@Composable
private fun McpSection() {
    val vm: McpSettingsViewModel = hiltViewModel()
    val enabled by vm.enabled.collectAsState()
    val servers by vm.servers.collectAsState()
    val statuses by vm.statuses.collectAsState()
    val busy by vm.busy.collectAsState()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var selectedCatalogId by remember { mutableStateOf<String?>(null) }
    var catalogKey by remember { mutableStateOf("") }
    var catalogSlug by remember { mutableStateOf("") }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var showManual by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    SettingsSection("Connections (MCP)") {
        Text(
            "Connect remote MCP servers (Slack, GitHub, Notion, your own…) and their tools become " +
                "available to agents. ⚠ Unlike everything else in Knit, calls to these tools send " +
                "data to that server. Off by default; tokens are stored encrypted.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Enable MCP connections", style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                Text(
                    "Off = Knit stays fully on-device",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
            }
            Switch(checked = enabled, onCheckedChange = { vm.setEnabled(it) })
        }

        if (enabled) {
            // ── Connected servers (compact: 2 lines each, no wrapping URLs) ──
            if (servers.isNotEmpty()) {
                servers.forEach { server ->
                    val status = statuses.firstOrNull { it.name == server.name }
                    val sub = when {
                        !server.enabled -> "Off"
                        status?.error != null -> "⚠ ${status.error}"
                        status != null -> "Connected · ${status.toolCount} tools"
                        else -> server.url
                    }
                    val subColor = when {
                        status?.error != null && server.enabled -> MaterialTheme.colorScheme.error
                        status != null && server.enabled -> KnitTheme.colors.plum900
                        else -> KnitTheme.colors.smoke
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                server.name,
                                style = KnitTheme.typography.body,
                                color = KnitTheme.colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                sub,
                                style = KnitTheme.typography.caption,
                                color = subColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(checked = server.enabled, onCheckedChange = { vm.setServerEnabled(server.id, it) })
                        TextButton(onClick = { vm.removeServer(server.id) }) {
                            Text("Remove", style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            // ── Catalog: collapsed = one row per provider; expands on tap ──
            Text("Add from catalog", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
            vm.catalog.forEach { entry ->
                val isOpen = selectedCatalogId == entry.id
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, KnitTheme.colors.borderDefault, RoundedCornerShape(KnitTheme.radius.sm))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.name, style = KnitTheme.typography.body, color = KnitTheme.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.category, style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                        }
                        TextButton(onClick = {
                            selectedCatalogId = if (isOpen) null else entry.id
                            catalogKey = ""; catalogSlug = ""; catalogError = null
                        }) {
                            Text(
                                if (isOpen) "Close" else "Connect",
                                style = KnitTheme.typography.caption,
                                color = KnitTheme.colors.brandPrimary,
                            )
                        }
                    }
                    if (isOpen) {
                        Text(entry.description, style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                        Text(entry.helpText, style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
                        TextButton(
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(entry.helpUrl),
                                        ),
                                    )
                                }
                            },
                            contentPadding = PaddingValues(0.dp),
                        ) { Text("Open ${entry.helpUrl}", style = KnitTheme.typography.caption, color = KnitTheme.colors.brandPrimary) }
                        if (entry.needsSlug) {
                            OutlinedTextField(
                                value = catalogSlug,
                                onValueChange = { catalogSlug = it },
                                singleLine = true,
                                label = { Text("Server slug", style = KnitTheme.typography.caption) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        OutlinedTextField(
                            value = catalogKey,
                            onValueChange = { catalogKey = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(entry.keyLabel, style = KnitTheme.typography.caption) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        KnitOutlinedButton(
                            onClick = {
                                catalogError = vm.addFromCatalog(entry, catalogKey, catalogSlug)
                                if (catalogError == null) {
                                    selectedCatalogId = null; catalogKey = ""; catalogSlug = ""
                                }
                            },
                            enabled = catalogKey.isNotBlank() && (!entry.needsSlug || catalogSlug.isNotBlank()),
                            label = "Connect ${entry.name}",
                        )
                        catalogError?.let {
                            Text(it, style = KnitTheme.typography.caption, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // ── Manual add (collapsed by default) ──
            TextButton(onClick = { showManual = !showManual }, contentPadding = PaddingValues(0.dp)) {
                Text(
                    if (showManual) "Hide manual setup" else "Add manually (any MCP server URL)",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.brandPrimary,
                )
            }
            if (showManual) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Name", style = KnitTheme.typography.caption) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    label = { Text("Server URL (https://…)", style = KnitTheme.typography.caption) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Bearer token (optional)", style = KnitTheme.typography.caption) },
                    modifier = Modifier.fillMaxWidth(),
                )
                KnitOutlinedButton(
                    onClick = {
                        addError = vm.addServer(name, url, token)
                        if (addError == null) { name = ""; url = ""; token = "" }
                    },
                    enabled = url.isNotBlank(),
                    label = "Add server",
                )
                addError?.let {
                    Text(it, style = KnitTheme.typography.caption, color = MaterialTheme.colorScheme.error)
                }
            }

            KnitOutlinedButton(
                onClick = { vm.refresh() },
                enabled = !busy && servers.any { it.enabled },
                label = if (busy) "Connecting…" else "Reconnect all",
            )
        }
    }
}

/** Remote model — connect to a bigger model running on the user's laptop
 *  (Ollama on the LAN). Opt-in, off by default; prompts leave the phone. */
@Composable
private fun RemoteModelSection() {
    val vm: RemoteModelViewModel = hiltViewModel()
    val s by vm.settings.collectAsState()
    val testing by vm.testing.collectAsState()
    val testResult by vm.testResult.collectAsState()
    var url by remember(s.baseUrl) { mutableStateOf(s.baseUrl) }
    var model by remember(s.model) { mutableStateOf(s.model) }
    var family by remember(s.family) { mutableStateOf(s.family) }
    var apiKey by remember(s.apiKey) { mutableStateOf(s.apiKey) }
    var saveError by remember { mutableStateOf<String?>(null) }

    SettingsSection("Remote model (laptop)") {
        Text(
            "Run a bigger model on your laptop with Ollama and use it from the phone over the same Wi-Fi. " +
                "⚠ Prompts leave the phone to your laptop. Off by default; on-device models stay the default.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Enable remote model", style = KnitTheme.typography.body, color = KnitTheme.colors.ink)
                Text(
                    if (s.enabled) "Shows up in the model picker under 'Remote'" else "Off = fully on-device",
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.smoke,
                )
            }
            Switch(checked = s.enabled, onCheckedChange = { vm.setEnabled(it) })
        }

        if (s.enabled) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                label = { Text("Ollama URL (http://<laptop-ip>:11434)", style = KnitTheme.typography.caption) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                singleLine = true,
                label = { Text("Model name (e.g. qwen3:1.7b, llama3.2)", style = KnitTheme.typography.caption) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Prompt format (match your model)", style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                vm.families.forEach { fam ->
                    val selected = family == fam
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(KnitTheme.radius.sm))
                            .background(if (selected) KnitTheme.colors.plum50 else KnitTheme.colors.surfaceWhite)
                            .border(
                                0.5.dp,
                                if (selected) KnitTheme.colors.plum900 else KnitTheme.colors.borderDefault,
                                RoundedCornerShape(KnitTheme.radius.sm),
                            )
                            .clickable { family = fam }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            fam,
                            style = KnitTheme.typography.caption,
                            color = if (selected) KnitTheme.colors.plum900 else KnitTheme.colors.smoke,
                        )
                    }
                }
            }
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("API key (optional)", style = KnitTheme.typography.caption) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KnitOutlinedButton(
                    onClick = { saveError = vm.save(url, model, family, apiKey) },
                    enabled = url.isNotBlank() && model.isNotBlank(),
                    label = "Save",
                    modifier = Modifier.weight(1f),
                )
                KnitOutlinedButton(
                    onClick = { vm.test() },
                    enabled = !testing && s.configured,
                    label = if (testing) "Testing…" else "Test connection",
                    modifier = Modifier.weight(1f),
                )
            }
            saveError?.let {
                Text(it, style = KnitTheme.typography.caption, color = MaterialTheme.colorScheme.error)
            }
            testResult?.let {
                Text(
                    if (it == "OK") "✓ Reachable — pick it in the model picker under 'Remote'." else "⚠ $it",
                    style = KnitTheme.typography.caption,
                    color = if (it == "OK") KnitTheme.colors.plum900 else MaterialTheme.colorScheme.error,
                )
            }
            Text(
                "Setup: on your laptop run `ollama serve`, then `ollama pull <model>`. Find your laptop's " +
                    "IP (ipconfig / ifconfig) and use http://<that-ip>:11434. Phone and laptop must share Wi-Fi.",
                style = KnitTheme.typography.caption,
                color = KnitTheme.colors.smoke,
            )
        }
    }
}

/** Generation section — sampling knobs (temperature, top-k, top-p, max
 *  tokens, repeat penalty) applied to the next message on both backends. */
@Composable
private fun GenerationSection() {
    val vm: GenerationSettingsViewModel = hiltViewModel()
    val p by vm.params.collectAsState()

    SettingsSection("Generation") {
        Text(
            "How the model samples each reply. Applies to your next message — no reload needed. " +
                "Lower temperature = focused and repeatable; higher = more creative.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )

        SliderRow(
            label = "Temperature",
            value = p.temperature,
            valueText = String.format(java.util.Locale.US, "%.2f", p.temperature),
            range = com.privateai.gallery.inference.GenerationParams.TEMP_MIN..com.privateai.gallery.inference.GenerationParams.TEMP_MAX,
            onChange = { vm.setTemperature(it) },
        )
        SliderRow(
            label = "Top-K",
            value = p.topK.toFloat(),
            valueText = if (p.topK == 0) "off" else p.topK.toString(),
            range = com.privateai.gallery.inference.GenerationParams.TOPK_MIN.toFloat()..com.privateai.gallery.inference.GenerationParams.TOPK_MAX.toFloat(),
            steps = 0,
            onChange = { vm.setTopK(it.toInt()) },
        )
        SliderRow(
            label = "Top-P",
            value = p.topP,
            valueText = String.format(java.util.Locale.US, "%.2f", p.topP),
            range = com.privateai.gallery.inference.GenerationParams.TOPP_MIN..com.privateai.gallery.inference.GenerationParams.TOPP_MAX,
            onChange = { vm.setTopP(it) },
        )
        SliderRow(
            label = "Max new tokens",
            value = p.maxTokens.toFloat(),
            valueText = p.maxTokens.toString(),
            range = com.privateai.gallery.inference.GenerationParams.MAXTOK_MIN.toFloat()..com.privateai.gallery.inference.GenerationParams.MAXTOK_MAX.toFloat(),
            onChange = { vm.setMaxTokens(it.toInt()) },
        )
        SliderRow(
            label = "Repeat penalty",
            value = p.repeatPenalty,
            valueText = String.format(java.util.Locale.US, "%.2f", p.repeatPenalty),
            range = com.privateai.gallery.inference.GenerationParams.PENALTY_MIN..com.privateai.gallery.inference.GenerationParams.PENALTY_MAX,
            onChange = { vm.setRepeatPenalty(it) },
        )

        KnitOutlinedButton(onClick = { vm.reset() }, label = "Reset to defaults")
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = KnitTheme.typography.body, color = KnitTheme.colors.ink, modifier = Modifier.weight(1f))
            Text(valueText, style = KnitTheme.typography.caption, color = KnitTheme.colors.peach700)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
        )
    }
}

/** Voice section — download / remove the on-device STT (Whisper) and TTS
 *  (VITS) models, both fully offline. */
@Composable
private fun VoiceSection() {
    val vm: VoiceSettingsViewModel = hiltViewModel()
    val sttReady by vm.sttReady.collectAsState()
    val sttDownloading by vm.sttDownloading.collectAsState()
    val sttProgress by vm.sttProgress.collectAsState()
    val ttsReady by vm.ttsReady.collectAsState()
    val ttsDownloading by vm.ttsDownloading.collectAsState()
    val ttsProgress by vm.ttsProgress.collectAsState()
    val speakReplies by vm.speakReplies.collectAsState()
    val error by vm.error.collectAsState()

    SettingsSection("Voice (on-device)") {
        Text(
            "Speech that runs entirely on this phone — audio never leaves the device, unlike the default " +
                "Android voice keyboard.",
            style = KnitTheme.typography.caption,
            color = KnitTheme.colors.smoke,
        )

        // ---- Speech-to-text (mic input) ----
        Text("Speech-to-text (mic 🎙)", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
        when {
            sttReady -> {
                Text("Installed ✓", style = KnitTheme.typography.body, color = KnitTheme.colors.plum900)
                KnitOutlinedButton(onClick = { vm.deleteStt() }, label = "Remove STT model")
            }
            sttDownloading -> {
                val p = sttProgress
                val pct = if (p != null && p.totalBytes > 0) (p.downloadedBytes * 100 / p.totalBytes).toInt() else 0
                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                Text("Downloading Whisper… $pct%", style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
            }
            else -> {
                KnitOutlinedButton(onClick = { vm.downloadStt() }, label = "Download STT model (101 MB)")
            }
        }

        Spacer(Modifier.height(8.dp))

        // ---- Text-to-speech (spoken replies) ----
        Text("Text-to-speech (spoken replies)", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
        when {
            ttsReady -> {
                Text("Installed ✓", style = KnitTheme.typography.body, color = KnitTheme.colors.plum900)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Speak agent replies aloud",
                        style = KnitTheme.typography.body,
                        color = KnitTheme.colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = speakReplies, onCheckedChange = { vm.setSpeakReplies(it) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KnitOutlinedButton(onClick = { vm.testVoice() }, label = "Test voice", modifier = Modifier.weight(1f))
                    KnitOutlinedButton(onClick = { vm.deleteTts() }, label = "Remove", modifier = Modifier.weight(1f))
                }
            }
            ttsDownloading -> {
                val p = ttsProgress
                val pct = if (p != null && p.totalBytes > 0) (p.downloadedBytes * 100 / p.totalBytes).toInt() else 0
                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                Text("Downloading voice… $pct%", style = KnitTheme.typography.caption, color = KnitTheme.colors.smoke)
            }
            else -> {
                KnitOutlinedButton(onClick = { vm.downloadTts() }, label = "Download TTS voice (40 MB)")
            }
        }

        error?.let {
            Text(it, style = KnitTheme.typography.caption, color = KnitTheme.colors.danger)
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
private fun BulletLine(text: String, accent: androidx.compose.ui.graphics.Color? = null) {
    Row(verticalAlignment = Alignment.Top) {
        Text("•  ", style = KnitTheme.typography.body, color = accent ?: KnitTheme.colors.brandAccent)
        Text(
            text,
            style = KnitTheme.typography.body,
            color = accent ?: KnitTheme.colors.ink,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun KnitOutlinedButton(
    onClick: () -> Unit,
    label: String,
    enabled: Boolean = true,
    // Defaults to full width (single-button rows). Pass Modifier.weight(1f)
    // when placing two side-by-side in a Row, or the first button eats the
    // whole width and shoves the second off-screen.
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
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

// ---------------------------------------------------------------------------
// Agent Detail
// ---------------------------------------------------------------------------

@Composable
private fun AgentDetailScreen(
    agent: AgentSpec,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val favorites by viewModel.favoriteAgentIds.collectAsState()
    val chats by viewModel.chats.collectAsState()
    val isFavorite = agent.agentId in favorites
    val isBuiltin = viewModel.isBuiltinAgent(agent.agentId)
    val agentChats = remember(chats, agent.agentId) {
        chats.filter { it.agentId == agent.agentId }.take(5)
    }
    var showPrompt by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(KnitTheme.colors.backgroundApp)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KnitTheme.colors.surfaceWhite)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { viewModel.backFromAgentDetail() }) {
                    Text("← Back", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.body)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { viewModel.toggleFavoriteAgent(agent.agentId) }) {
                    Text(
                        if (isFavorite) "★" else "☆",
                        style = KnitTheme.typography.h2,
                        color = if (isFavorite) KnitTheme.colors.brandAccent else KnitTheme.colors.smoke,
                    )
                }
                if (!isBuiltin) {
                    TextButton(onClick = { viewModel.startEditingAgent(agent) }) {
                        Text("Edit", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.body)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                // Hero
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KnitTheme.colors.plum50)
                        .padding(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AgentIcon(
                            agentId = agent.agentId,
                            emoji = agent.icon,
                            boxSize = 72.dp,
                            iconSize = 36.dp,
                            background = KnitTheme.colors.surfaceWhite,
                            textStyle = KnitTheme.typography.h1.copy(fontSize = 36.sp),
                        )
                        Text(agent.name, style = KnitTheme.typography.h1, color = KnitTheme.colors.plum900)
                        if (agent.description.isNotBlank()) {
                            Text(
                                agent.description,
                                style = KnitTheme.typography.body,
                                color = KnitTheme.colors.plum700,
                                textAlign = TextAlign.Center,
                            )
                        }
                        // Badges
                        val hasBadges = agent.usesTools || agent.hasKnowledge || agent.knowledgeFile != null
                        if (hasBadges) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (agent.usesTools) AgentBadge("🔧 Tools")
                                if (agent.hasKnowledge || agent.knowledgeFile != null) AgentBadge("📎 Knowledge")
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    // System prompt (collapsible)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(KnitTheme.radius.lg),
                        color = KnitTheme.colors.surfaceWhite,
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showPrompt = !showPrompt }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "System Prompt",
                                    style = KnitTheme.typography.h3,
                                    color = KnitTheme.colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (showPrompt) "▲" else "▼",
                                    style = KnitTheme.typography.caption,
                                    color = KnitTheme.colors.smoke,
                                )
                            }
                            if (showPrompt) {
                                HorizontalDivider(color = KnitTheme.colors.borderDefault)
                                Text(
                                    agent.systemPrompt,
                                    style = KnitTheme.typography.caption,
                                    color = KnitTheme.colors.smoke,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }

                    // Knowledge file info
                    val kbFile = remember(agent.agentId) {
                        java.io.File(viewModel.getKnowledgeDir(), "${agent.agentId}.txt")
                    }
                    val hasBundledKb = agent.knowledgeFile != null
                    val hasCustomKb = kbFile.exists()
                    if (hasBundledKb || hasCustomKb) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(KnitTheme.radius.lg),
                            color = KnitTheme.colors.surfaceWhite,
                            border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("📎 Knowledge", style = KnitTheme.typography.h3, color = KnitTheme.colors.ink)
                                    Text(
                                        when {
                                            hasBundledKb -> "Bundled: ${agent.knowledgeFile}"
                                            else -> "Custom file · ${formatBytes(kbFile.length())}"
                                        },
                                        style = KnitTheme.typography.caption,
                                        color = KnitTheme.colors.smoke,
                                    )
                                }
                                if (!isBuiltin && hasCustomKb) {
                                    TextButton(onClick = { viewModel.startEditingAgent(agent) }) {
                                        Text("Update", color = KnitTheme.colors.brandPrimary, style = KnitTheme.typography.caption)
                                    }
                                }
                            }
                        }
                    }

                    // Example prompts
                    if (agent.examples.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("EXAMPLE PROMPTS", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
                            agent.examples.forEach { ex ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.selectAgent(agent) },
                                    shape = RoundedCornerShape(KnitTheme.radius.md),
                                    color = KnitTheme.colors.linen,
                                    border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                                ) {
                                    Text(
                                        ex,
                                        style = KnitTheme.typography.body,
                                        color = KnitTheme.colors.ink,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Recent sessions
                    if (agentChats.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("RECENT CHATS", style = KnitTheme.typography.overline, color = KnitTheme.colors.smoke)
                            agentChats.forEach { summary ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.openChat(summary) },
                                    shape = RoundedCornerShape(KnitTheme.radius.md),
                                    color = KnitTheme.colors.surfaceWhite,
                                    border = androidx.compose.foundation.BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            summary.title ?: "Untitled session",
                                            style = KnitTheme.typography.h3,
                                            color = KnitTheme.colors.ink,
                                        )
                                        if (!summary.lastMessage.isNullOrBlank()) {
                                            Text(
                                                summary.lastMessage,
                                                style = KnitTheme.typography.caption,
                                                color = KnitTheme.colors.smoke,
                                                maxLines = 2,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            relativeTime(summary.updatedAt),
                                            style = KnitTheme.typography.caption,
                                            color = KnitTheme.colors.mist,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Delete (custom agents only)
                    if (!isBuiltin) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Delete Agent", color = androidx.compose.ui.graphics.Color(0xFFB00020), style = KnitTheme.typography.body)
                        }
                    }

                    Spacer(Modifier.height(80.dp))
                }
            }

            // Fixed bottom bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = KnitTheme.colors.surfaceWhite,
                shadowElevation = 8.dp,
            ) {
                androidx.compose.material3.Button(
                    onClick = { viewModel.selectAgent(agent) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = KnitTheme.colors.brandPrimary,
                    ),
                    shape = RoundedCornerShape(KnitTheme.radius.md),
                ) {
                    Text("Start Chatting", style = KnitTheme.typography.h3, color = KnitTheme.colors.cream)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete ${agent.name}?", style = KnitTheme.typography.h3) },
            text = { Text("All conversations with this agent will remain in the Chats tab but the agent won't be available for new chats.", style = KnitTheme.typography.body, color = KnitTheme.colors.smoke) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteAgent(agent.agentId)
                    showDeleteConfirm = false
                }) {
                    Text("Delete", color = androidx.compose.ui.graphics.Color(0xFFB00020))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Onboarding
// ---------------------------------------------------------------------------

private data class OnboardingPage(val emoji: String, val title: String, val body: String)

private val ONBOARDING_PAGES = listOf(
    OnboardingPage(
        emoji = "🔒",
        title = "Completely private",
        body = "Your conversations never leave this device. The AI runs entirely on-device — no cloud, no servers, no accounts.",
    ),
    OnboardingPage(
        emoji = "✈️",
        title = "Works offline",
        body = "Once the model is downloaded, Knit works in airplane mode. No Wi-Fi needed to chat, think, or create.",
    ),
    OnboardingPage(
        emoji = "🤖",
        title = "Your agents, your rules",
        body = "Create agents for any task — research, writing, coding, or daily questions. Give each one a custom personality and knowledge base.",
    ),
)

@Composable
private fun OnboardingScreen(onDone: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    val current = ONBOARDING_PAGES[page]
    val isLast = page == ONBOARDING_PAGES.size - 1

    Surface(modifier = Modifier.fillMaxSize(), color = KnitTheme.colors.backgroundApp) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))

            // Page indicator dots
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ONBOARDING_PAGES.indices.forEach { i ->
                    Box(
                        modifier = Modifier
                            .size(if (i == page) 20.dp else 6.dp, 6.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                            .background(
                                if (i == page) KnitTheme.colors.brandPrimary else KnitTheme.colors.borderDefault
                            ),
                    )
                }
            }

            Spacer(Modifier.height(40.dp))

            Text(
                current.emoji,
                style = KnitTheme.typography.h1.copy(fontSize = 64.sp),
            )

            Spacer(Modifier.height(24.dp))

            Text(
                current.title,
                style = KnitTheme.typography.h1,
                color = KnitTheme.colors.ink,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )

            Spacer(Modifier.height(16.dp))

            Text(
                current.body,
                style = KnitTheme.typography.body,
                color = KnitTheme.colors.smoke,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )

            Spacer(Modifier.weight(1f))

            androidx.compose.material3.Button(
                onClick = { if (isLast) onDone() else page++ },
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(KnitTheme.radius.md),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = KnitTheme.colors.brandPrimary,
                ),
            ) {
                Text(
                    if (isLast) "Get started" else "Next",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.cream,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }

            if (!isLast) {
                TextButton(onClick = onDone) {
                    Text("Skip", color = KnitTheme.colors.smoke, style = KnitTheme.typography.caption)
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
