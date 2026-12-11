package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.action.ComposeHints
import ai.intentkey.core.action.ComposeKind
import ai.intentkey.ime.Panel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Write for me: the typed or dictated instruction becomes a ready-to-send message or document. */
@Composable
internal fun WritePanel(panel: Panel.Write, chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val ready = !panel.loading && panel.error == null && panel.body.isNotEmpty()
    PanelScaffold(
        title = stringResource(R.string.write_title),
        onClose = callbacks::onClosePanel,
        footer = if (ready) {
            {
                if (panel.subject.isNotEmpty()) {
                    TextButton(onClick = callbacks::onCopyWriteSubject) {
                        Text(stringResource(if (panel.subjectCopied) R.string.write_subject_copied else R.string.write_copy_subject))
                    }
                }
                Button(onClick = callbacks::onInsertWrite) { Text(stringResource(R.string.action_insert)) }
            }
        } else {
            null
        },
    ) {
        if (panel.needsInstruction) {
            PanelText(stringResource(R.string.write_how))
            return@PanelScaffold
        }
        Text("“${panel.instruction}”", color = Color(palette.onSurfaceMuted), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        ChipRow {
            ComposeKind.entries.forEach { kind -> Chip(stringResource(kindLabel(kind)), panel.kind == kind) { callbacks.onWriteKind(kind) } }
        }
        ComposeHints.nativeScript(chrome.activeLanguage)?.let { native ->
            ChipRow {
                Chip(stringResource(scriptLabel(native)), panel.script == native) { callbacks.onWriteScript(native) }
                Chip(stringResource(R.string.reply_script_latn), panel.script == "Latn") { callbacks.onWriteScript("Latn") }
            }
        }
        Spacer(Modifier.height(6.dp))
        when {
            panel.loading -> Loading(stringResource(R.string.write_loading))
            panel.error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                PanelText(errorMessage(panel.error))
                OutlinedButton(onClick = callbacks::onRetryWrite) { Text(stringResource(R.string.action_retry)) }
            }
            else -> Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(palette.key))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (panel.subject.isNotEmpty()) {
                    Text(panel.subject, color = Color(palette.onSurface), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                }
                Text(panel.body, color = Color(palette.onSurface), fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
        if (ready) {
            Spacer(Modifier.height(6.dp))
            PanelText(stringResource(R.string.write_note), muted = true, size = 12)
        }
    }
}

/** A web answer to the typed question, with its sources underneath. */
@Composable
internal fun ResearchPanel(panel: Panel.Research, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val ready = !panel.loading && panel.error == null && panel.answer.isNotEmpty()
    PanelScaffold(
        title = stringResource(R.string.research_title),
        onClose = callbacks::onClosePanel,
        footer = if (ready) {
            {
                TextButton(onClick = callbacks::onCopyResearch) { Text(stringResource(R.string.research_copy)) }
                Button(onClick = callbacks::onInsertResearch) { Text(stringResource(R.string.action_insert)) }
            }
        } else {
            null
        },
    ) {
        if (panel.needsQuery) {
            PanelText(stringResource(R.string.research_how))
            return@PanelScaffold
        }
        Text("“${panel.query}”", color = Color(palette.onSurfaceMuted), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        when {
            panel.loading -> Loading(stringResource(R.string.research_loading))
            panel.error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                PanelText(errorMessage(panel.error))
                OutlinedButton(onClick = callbacks::onRetryResearch) { Text(stringResource(R.string.action_retry)) }
            }
            else -> {
                PanelText(panel.answer)
                if (panel.sources.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Label(stringResource(R.string.research_sources))
                    panel.sources.forEach { source ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.research_open_source)) { callbacks.onOpenSource(source.url) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("↗ ${source.title}", color = Color(palette.accent), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                PanelText(stringResource(R.string.research_note), muted = true, size = 12)
            }
        }
    }
}

/** Clipboard memory: pinned items first, then recent copies. Tap to insert. */
@Composable
internal fun ClipboardPanel(panel: Panel.Clipboard, callbacks: ImeUiCallbacks) {
    PanelScaffold(
        title = stringResource(R.string.clipboard_title),
        onClose = callbacks::onClosePanel,
        footer = if (panel.recent.isNotEmpty()) {
            { TextButton(onClick = callbacks::onClearClips) { Text(stringResource(R.string.clipboard_clear)) } }
        } else {
            null
        },
    ) {
        if (panel.pinned.isNotEmpty()) {
            Label(stringResource(R.string.clipboard_pinned))
            panel.pinned.forEach { clip ->
                ClipRow(clip.text, pinned = true, onInsert = { callbacks.onInsertClip(clip.text) }, onPin = { callbacks.onUnpinClip(clip.id) }, onDelete = null)
            }
            Spacer(Modifier.height(6.dp))
        }
        Label(stringResource(R.string.clipboard_recent))
        when {
            !panel.enabled -> PanelText(stringResource(R.string.clipboard_off), muted = true, size = 13)
            panel.recent.isEmpty() -> PanelText(stringResource(R.string.clipboard_empty), muted = true, size = 13)
            else -> panel.recent.forEach { clip ->
                val alreadyPinned = panel.pinned.any { it.text == clip.text }
                ClipRow(
                    clip.text,
                    pinned = alreadyPinned,
                    onInsert = { callbacks.onInsertClip(clip.text) },
                    onPin = if (alreadyPinned) null else ({ callbacks.onPinClip(clip.text) }),
                    onDelete = { callbacks.onForgetClip(clip.id) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        PanelText(stringResource(R.string.clipboard_note), muted = true, size = 12)
    }
}

@Composable
private fun ClipRow(text: String, pinned: Boolean, onInsert: () -> Unit, onPin: (() -> Unit)?, onDelete: (() -> Unit)?) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(palette.key)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.clipboard_insert), onClick = onInsert)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(text, color = Color(palette.onSurface), fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (onPin != null) {
            IconButton(onClick = onPin, modifier = Modifier.size(44.dp)) {
                Icon(
                    if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    stringResource(if (pinned) R.string.clipboard_unpin else R.string.clipboard_pin),
                    tint = Color(if (pinned) palette.accent else palette.hint),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.clipboard_forget), tint = Color(palette.hint), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun Loading(text: String) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color(palette.accent))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Color(palette.onSurfaceMuted), fontSize = 14.sp)
    }
}

private fun kindLabel(kind: ComposeKind) = when (kind) {
    ComposeKind.MESSAGE -> R.string.write_kind_message
    ComposeKind.EMAIL -> R.string.write_kind_email
    ComposeKind.LEAVE -> R.string.write_kind_leave
    ComposeKind.APPLICATION -> R.string.write_kind_application
    ComposeKind.FOLLOW_UP -> R.string.write_kind_follow_up
    ComposeKind.APOLOGY -> R.string.write_kind_apology
    ComposeKind.THANKS -> R.string.write_kind_thanks
    ComposeKind.QUOTATION -> R.string.write_kind_quotation
}

/** Ask AI: typed text or a copied message, answered in a chosen mode. */
@Composable
internal fun AskPanel(panel: Panel.Ask, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val ready = !panel.loading && panel.error == null && panel.answer.isNotEmpty()
    PanelScaffold(
        title = stringResource(R.string.ask_title),
        onClose = callbacks::onClosePanel,
        footer = if (ready) {
            {
                TextButton(onClick = callbacks::onContinueInApp) { Text(stringResource(R.string.ask_continue)) }
                TextButton(onClick = callbacks::onCopyAnswer) { Text(stringResource(R.string.action_copy)) }
                Button(onClick = callbacks::onInsertAnswer) { Text(stringResource(R.string.action_insert)) }
            }
        } else {
            null
        },
    ) {
        if (panel.needsPrompt) {
            PanelText(stringResource(R.string.ask_how))
            return@PanelScaffold
        }
        val source = if (panel.fromClipboard) stringResource(R.string.ask_from_clipboard) + " " else ""
        Text("$source“${panel.prompt}”", color = Color(palette.onSurfaceMuted), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        ChipRow {
            val modes = buildList {
                add(ai.intentkey.core.action.AskMode.CHAT to R.string.ask_mode_ask)
                add(ai.intentkey.core.action.AskMode.EXPLAIN to R.string.ask_mode_explain)
                add(ai.intentkey.core.action.AskMode.SUMMARIZE to R.string.ask_mode_summarize)
                if (!panel.fromClipboard) add(ai.intentkey.core.action.AskMode.COMPLETE to R.string.ask_mode_complete)
                add(ai.intentkey.core.action.AskMode.DECIDE to R.string.ask_mode_decide)
            }
            modes.forEach { (mode, label) -> Chip(stringResource(label), panel.mode == mode) { callbacks.onAskMode(mode) } }
        }
        Spacer(Modifier.height(6.dp))
        when {
            panel.loading -> Loading(stringResource(R.string.assistant_thinking))
            panel.error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                PanelText(errorMessage(panel.error))
                OutlinedButton(onClick = callbacks::onRetryAsk) { Text(stringResource(R.string.action_retry)) }
            }
            else -> {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(palette.key))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) { Text(panel.answer, color = Color(palette.onSurface), fontSize = 15.sp, lineHeight = 21.sp) }
                panel.tasks.forEachIndexed { index, task -> PlannedRow(task, index in panel.added) { callbacks.onAddAskTask(index) } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.rating_question), color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
                    IconButton(onClick = { callbacks.onRateAnswer(true) }) {
                        Icon(
                            if (panel.helpful == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                            stringResource(if (panel.helpful == true) R.string.rating_helpful_selected else R.string.rating_helpful),
                            tint = Color(if (panel.helpful == true) palette.accent else palette.onSurfaceMuted),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = { callbacks.onRateAnswer(false) }) {
                        Icon(
                            if (panel.helpful == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                            stringResource(if (panel.helpful == false) R.string.rating_not_helpful_selected else R.string.rating_not_helpful),
                            tint = Color(if (panel.helpful == false) palette.accent else palette.onSurfaceMuted),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (panel.helpful != null) Text(stringResource(R.string.rating_thanks), color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
                }
            }
        }
    }
}

/** Tasks found in a message, each with Add, and Add all. */
@Composable
internal fun TasksPanel(panel: Panel.Tasks, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val ready = !panel.loading && panel.error == null && panel.tasks.isNotEmpty()
    PanelScaffold(
        title = stringResource(R.string.tasks_title),
        onClose = callbacks::onClosePanel,
        footer = if (ready && panel.added.size < panel.tasks.size) {
            { Button(onClick = callbacks::onAddAllPlanned) { Text(stringResource(R.string.tasks_add_all)) } }
        } else {
            null
        },
    ) {
        if (panel.needsText) {
            PanelText(stringResource(R.string.tasks_how))
            return@PanelScaffold
        }
        Text("“${panel.source}”", color = Color(palette.onSurfaceMuted), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        when {
            panel.loading -> Loading(stringResource(R.string.tasks_loading))
            panel.error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                PanelText(errorMessage(panel.error))
                OutlinedButton(onClick = callbacks::onRetryTasks) { Text(stringResource(R.string.action_retry)) }
            }
            panel.tasks.isEmpty() -> PanelText(panel.summary.ifBlank { stringResource(R.string.tasks_none) })
            else -> {
                panel.tasks.forEachIndexed { index, task -> PlannedRow(task, index in panel.added) { callbacks.onAddPlanned(index) } }
                Spacer(Modifier.height(6.dp))
                PanelText(stringResource(R.string.tasks_note), muted = true, size = 12)
            }
        }
    }
}

@Composable
private fun PlannedRow(task: ai.intentkey.core.action.PlannedTask, added: Boolean, onAdd: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(palette.key))
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(task.title, color = Color(palette.onSurface), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(
                task.date?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }?.let { d ->
                    val today = java.time.LocalDate.now()
                    when (d) {
                        today -> stringResource(R.string.task_today)
                        today.plusDays(1) -> stringResource(R.string.task_tomorrow)
                        else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))
                    }
                },
                task.time,
            ).ifEmpty { listOf(stringResource(R.string.task_no_date)) }.joinToString(" · ")
            Text(meta, color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
        }
        if (added) {
            Text(stringResource(R.string.task_added), color = Color(palette.accent), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp))
        } else {
            TextButton(onClick = onAdd) { Text(stringResource(R.string.task_add)) }
        }
    }
}
