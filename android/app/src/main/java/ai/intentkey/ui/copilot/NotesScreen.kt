package ai.intentkey.ui.copilot

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.data.NOTE_TAGS
import ai.intentkey.data.PinnedClip
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Notes (Universal Clipboard & Memory): addresses, links, templates and other text to paste again.
 * Pinned notes also appear in the keyboard's Clipboard panel. Stored on this phone only.
 */
@Composable
fun NotesScreen(onBack: () -> Unit, onOpenAssistant: () -> Unit = {}) {
    val context = LocalContext.current
    val graph = context.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val copied = stringResource(R.string.ime_copied)
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<PinnedClip?>(null) }
    var makingTask by remember { mutableStateOf<ai.intentkey.core.action.PlannedTask?>(null) }

    val notes = data?.pinnedClips.orEmpty()
        .filter { tag == null || it.tag == tag }
        .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.text.contains(query, ignoreCase = true) }
        .sortedByDescending { it.updatedAtMillis }

    ScreenScaffold(
        title = stringResource(R.string.tool_notes),
        onBack = onBack,
        snackbar = snackbar,
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = PinnedClip("", "", System.currentTimeMillis(), pinned = false) }) {
                Icon(Icons.Filled.Add, stringResource(R.string.notes_add))
            }
        },
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text(stringResource(R.string.notes_search)) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tag == null, onClick = { tag = null }, label = { Text(stringResource(R.string.task_all)) })
            NOTE_TAGS.forEach { t -> FilterChip(selected = tag == t, onClick = { tag = if (tag == t) null else t }, label = { Text(tagName(t)) }) }
        }
        if (data?.pinnedClips.isNullOrEmpty()) {
            InfoCard(title = stringResource(R.string.notes_empty_title), body = stringResource(R.string.notes_empty_body), icon = Icons.Filled.StickyNote2)
        }
        val (pinned, others) = notes.partition { it.pinned }
        if (pinned.isNotEmpty()) {
            SectionHeader(stringResource(R.string.clipboard_pinned))
            pinned.forEach { note -> NoteCard(note, onOpen = { editing = note }, onPin = { scope.launch { graph.privateData.saveNote(note.copy(pinned = false)) } }, onCopy = { copyText(context, note.text); scope.launch { snackbar.showSnackbar(copied) } }) }
        }
        if (others.isNotEmpty()) {
            SectionHeader(stringResource(R.string.notes_all))
            others.forEach { note -> NoteCard(note, onOpen = { editing = note }, onPin = { scope.launch { graph.privateData.saveNote(note.copy(pinned = true)) } }, onCopy = { copyText(context, note.text); scope.launch { snackbar.showSnackbar(copied) } }) }
        }
        Spacer(Modifier.height(72.dp))
    }

    editing?.let { note ->
        NoteDialog(
            note = note,
            onDismiss = { editing = null },
            onSave = { saved ->
                scope.launch { graph.privateData.saveNote(if (saved.id.isEmpty()) saved.copy(id = UUID.randomUUID().toString()) else saved) }
                editing = null
            },
            onDelete = if (note.id.isEmpty()) null else ({ scope.launch { graph.privateData.deleteNote(note.id) }; editing = null }),
            onMakeTask = if (note.id.isEmpty()) null else ({
                makingTask = ai.intentkey.core.action.PlannedTask(title = note.title.ifBlank { note.text.lineSequence().first() }.take(120), notes = note.text.take(300))
                editing = null
            }),
            onAskAssistant = if (note.id.isEmpty()) null else ({
                val named = if (note.title.isBlank()) "" else " (“${note.title}”)"
                graph.assistant.queue(context.getString(R.string.note_ask_prompt, named, note.text.take(3500)))
                editing = null
                onOpenAssistant()
            }),
        )
    }
    makingTask?.let { TaskSheet(existing = null, defaultDate = java.time.LocalDate.now(), prefill = it, onDismiss = { makingTask = null }) }
}

@Composable
private fun NoteCard(note: PinnedClip, onOpen: () -> Unit, onPin: () -> Unit, onCopy: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(1.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.notes_edit), onClick = onOpen),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
            if (note.title.isNotBlank()) Text(note.title, style = MaterialTheme.typography.titleMedium)
            Text(note.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.tag.isNotBlank()) Text("# " + tagName(note.tag), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onPin) {
                    Icon(if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, stringResource(if (note.pinned) R.string.clipboard_unpin else R.string.clipboard_pin), Modifier.size(20.dp))
                }
                IconButton(onClick = onCopy) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.action_copy), Modifier.size(20.dp)) }
            }
        }
    }
}

@Composable
private fun NoteDialog(
    note: PinnedClip,
    onDismiss: () -> Unit,
    onSave: (PinnedClip) -> Unit,
    onDelete: (() -> Unit)?,
    onMakeTask: (() -> Unit)? = null,
    onAskAssistant: (() -> Unit)? = null,
) {
    var title by remember { mutableStateOf(note.title) }
    var text by remember { mutableStateOf(note.text) }
    var tag by remember { mutableStateOf(note.tag) }
    var pinned by remember { mutableStateOf(note.pinned) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (note.id.isEmpty()) R.string.notes_add else R.string.notes_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(80) }, label = { Text(stringResource(R.string.notes_title)) }, singleLine = true)
                OutlinedTextField(value = text, onValueChange = { text = it.take(4000) }, label = { Text(stringResource(R.string.notes_text)) }, minLines = 3, modifier = Modifier.heightIn(max = 220.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NOTE_TAGS.forEach { t -> FilterChip(selected = tag == t, onClick = { tag = if (tag == t) "" else t }, label = { Text(tagName(t)) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.notes_pin_keyboard), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
                if (onMakeTask != null || onAskAssistant != null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onMakeTask != null) androidx.compose.material3.AssistChip(onClick = onMakeTask, label = { Text(stringResource(R.string.workflow_make_task)) })
                        if (onAskAssistant != null) androidx.compose.material3.AssistChip(onClick = onAskAssistant, label = { Text(stringResource(R.string.workflow_ask_assistant)) })
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(note.copy(title = title.trim(), text = text.trim(), tag = tag, pinned = pinned)) }) { Text(stringResource(R.string.task_save)) } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.task_delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

@Composable
private fun tagName(tag: String): String = stringResource(
    when (tag) {
        "address" -> R.string.note_tag_address
        "link" -> R.string.note_tag_link
        "template" -> R.string.note_tag_template
        "contact" -> R.string.note_tag_contact
        "idea" -> R.string.note_tag_idea
        else -> R.string.note_tag_text
    },
)
