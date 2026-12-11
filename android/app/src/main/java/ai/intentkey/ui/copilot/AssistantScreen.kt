package ai.intentkey.ui.copilot

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.AskMode
import ai.intentkey.core.action.ChatMessage
import ai.intentkey.core.action.PlannedTask
import ai.intentkey.core.assistant.Conversation
import ai.intentkey.data.PinnedClip
import ai.intentkey.ime.ui.errorMessage
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

@Composable
fun AssistantScreen(bottomBar: @Composable () -> Unit, initialPrompt: String?) {
    val context = LocalContext.current
    val graph = context.appGraph
    val session = graph.assistant
    val entries by session.entries.collectAsStateWithLifecycle()
    val loading by session.loading.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var input by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(AskMode.CHAT) }
    val list = rememberLazyListState()
    var consumed by rememberSaveable { mutableStateOf<String?>(null) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var makingTask by remember { mutableStateOf<PlannedTask?>(null) }
    val saved = stringResource(R.string.notes_saved)
    val copied = stringResource(R.string.ime_copied)
    val thanks = stringResource(R.string.rating_thanks)

    val pending by session.pending.collectAsStateWithLifecycle()
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val allowed = data?.cloudConsent != null
    LaunchedEffect(initialPrompt, allowed) {
        if (initialPrompt != null && initialPrompt != consumed && allowed) {
            consumed = initialPrompt
            session.startWith(initialPrompt)
        }
    }
    LaunchedEffect(pending, allowed) {
        if (pending != null && allowed) session.takePending()?.let { session.startWith(it) }
    }
    LaunchedEffect(entries.size, loading) { if (entries.isNotEmpty()) list.animateScrollToItem(entries.size + if (loading) 1 else 0) }

    ai.intentkey.ui.components.ScreenScaffold(
        title = stringResource(R.string.assistant_title),
        bottomBar = bottomBar,
        scrollable = false,
        snackbar = snackbar,
        actions = {
            IconButton(enabled = !loading, onClick = { showHistory = true }) { Icon(Icons.Filled.History, stringResource(R.string.assistant_history)) }
            if (entries.isNotEmpty()) {
                IconButton(enabled = !loading, onClick = session::newChat) { Icon(Icons.Filled.AddComment, stringResource(R.string.assistant_new_chat)) }
            }
        },
    ) {
        ConsentGate(stringResource(R.string.assistant_consent_title), stringResource(R.string.assistant_consent_body, processorName())) {
            Column(Modifier.weight(1f)) {
                LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Bubble(stringResource(R.string.assistant_greeting), mine = false) }
                    if (entries.isEmpty()) {
                        item {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    R.string.assistant_prompt_plan_day, R.string.assistant_prompt_week, R.string.assistant_prompt_leave,
                                    R.string.assistant_prompt_explain, R.string.assistant_prompt_decide,
                                ).forEach { res ->
                                    val prompt = stringResource(res)
                                    AssistChip(onClick = { scope.launch { session.send(prompt, AskMode.CHAT) } }, label = { Text(prompt) })
                                }
                            }
                        }
                    }
                    itemsIndexed(entries) { index, entry ->
                        when {
                            entry.role == ChatMessage.USER -> Bubble(entry.text, mine = true)
                            entry.error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                                Bubble(errorMessage(entry.error), mine = false, error = true)
                                TextButton(onClick = { scope.launch { session.retry(mode) } }) { Text(stringResource(R.string.action_retry)) }
                            }
                            else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Bubble(entry.text, mine = false)
                                entry.tasks.forEachIndexed { t, task ->
                                    SuggestedTaskCard(task, added = t in entry.added) { scope.launch { session.addTask(index, t) } }
                                }
                                val question = entries.getOrNull(index - 1)?.takeIf { it.role == ChatMessage.USER }?.text.orEmpty()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { copyText(context, entry.text); scope.launch { snackbar.showSnackbar(copied) } }) {
                                        Icon(Icons.Filled.ContentCopy, stringResource(R.string.action_copy), Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { shareText(context, entry.text) }) { Icon(Icons.Filled.Share, stringResource(R.string.action_share), Modifier.size(18.dp)) }
                                    IconButton(onClick = {
                                        scope.launch {
                                            graph.privateData.saveNote(PinnedClip(UUID.randomUUID().toString(), entry.text, System.currentTimeMillis(), title = question.take(40), pinned = false))
                                            snackbar.showSnackbar(saved)
                                        }
                                    }) { Icon(Icons.Filled.StickyNote2, stringResource(R.string.notes_save), Modifier.size(18.dp)) }
                                    IconButton(onClick = { makingTask = PlannedTask(title = question.ifBlank { entry.text }.lineSequence().first().take(120), notes = entry.text.take(300)) }) {
                                        Icon(Icons.Filled.AddTask, stringResource(R.string.workflow_make_task), Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    RatingButtons(entry.helpful) { helpful ->
                                        scope.launch { if (session.rate(index, helpful)) snackbar.showSnackbar(thanks) }
                                    }
                                }
                            }
                        }
                    }
                    if (loading) item { Thinking() }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AskMode.CHAT to R.string.ask_mode_chat, AskMode.EXPLAIN to R.string.ask_mode_explain,
                        AskMode.SUMMARIZE to R.string.ask_mode_summarize, AskMode.DECIDE to R.string.ask_mode_decide,
                    ).forEach { (m, label) -> FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(stringResource(label)) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.take(4000) },
                        placeholder = { Text(stringResource(R.string.assistant_input_hint)) },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4,
                        trailingIcon = { MicButton(graph.settings.current.activeLanguage) { input = it } },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        enabled = input.isNotBlank() && !loading,
                        onClick = {
                            val text = input
                            input = ""
                            scope.launch { session.send(text, mode) }
                        },
                        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (input.isNotBlank()) 1f else 0.3f)),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.assistant_send), tint = MaterialTheme.colorScheme.onPrimary) }
                }
            }
        }
    }

    if (showHistory) HistorySheet(onDismiss = { showHistory = false })
    makingTask?.let { TaskSheet(existing = null, defaultDate = LocalDate.now(), prefill = it, onDismiss = { makingTask = null }) }
}

/** Saved conversations: open one, delete one, start a new chat, or stop saving. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(onDismiss: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val session = graph.assistant
    val conversations by session.conversations.collectAsStateWithLifecycle()
    val currentId by session.currentId.collectAsStateWithLifecycle()
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val keep = data?.keepChatHistory ?: true
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.assistant_history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { session.newChat(); onDismiss() }) {
                    Icon(Icons.Filled.AddComment, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.assistant_new_chat))
                }
            }
            if (conversations.isEmpty()) {
                Text(
                    stringResource(if (keep) R.string.assistant_history_empty else R.string.assistant_history_off),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(conversations, key = { it.id }) { conversation ->
                    ConversationRow(conversation, current = conversation.id == currentId, onOpen = { session.open(conversation.id); onDismiss() }, onDelete = { scope.launch { session.delete(conversation.id) } })
                }
            }
            ai.intentkey.ui.components.SwitchRow(
                title = stringResource(R.string.assistant_keep_history),
                subtitle = stringResource(R.string.assistant_keep_history_desc),
                checked = keep,
                onCheckedChange = { on ->
                    scope.launch {
                        graph.privateData.setKeepChatHistory(on)
                        if (!on) session.deleteSaved(clearCurrent = false)
                    }
                },
            )
        }
    }
}

@Composable
private fun ConversationRow(conversation: Conversation, current: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val formatter = remember { java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT) }
    val time = java.time.Instant.ofEpochMilli(conversation.updatedAtMillis).atZone(java.time.ZoneId.systemDefault()).format(formatter)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen)
            .background(if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(conversation.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.assistant_history_meta, time, conversation.messages.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.assistant_history_delete, conversation.title)) }
    }
}

@Composable
private fun Bubble(text: String, mine: Boolean, error: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (mine) 20.dp else 6.dp, bottomEnd = if (mine) 6.dp else 20.dp))
                .background(
                    when {
                        mine -> MaterialTheme.colorScheme.inverseSurface
                        error -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    mine -> MaterialTheme.colorScheme.inverseOnSurface
                    error -> MaterialTheme.colorScheme.onErrorContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun Thinking() {
    val transition = rememberInfiniteTransition(label = "thinking")
    val pulse by transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        repeat(3) { i ->
            Box(Modifier.size(8.dp).alpha((if (i == 1) 1.3f - pulse else pulse).coerceIn(0f, 1f)).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(4.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.assistant_thinking), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
