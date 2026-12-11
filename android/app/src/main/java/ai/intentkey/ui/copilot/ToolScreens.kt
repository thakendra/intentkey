package ai.intentkey.ui.copilot

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.ComposeKind
import ai.intentkey.core.action.ComposeRequest
import ai.intentkey.core.action.Relationship
import ai.intentkey.core.action.ReplyRequest
import ai.intentkey.core.action.ReplyTone
import ai.intentkey.core.action.ResearchRequest
import ai.intentkey.core.action.ResearchSource
import ai.intentkey.data.PinnedClip
import ai.intentkey.ime.ui.errorMessage
import ai.intentkey.net.ActionError
import ai.intentkey.net.AssistOutcome
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.openUrl
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Smart Reply lives in the keyboard, where the conversation is. This screen shows the two ways to
 * use it and has a box to try it in, with IntentKey as the keyboard.
 */
@Composable
fun ReplyGuideScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val status = ai.intentkey.ui.rememberKeyboardStatus()
    var practice by rememberSaveable { mutableStateOf("") }

    ScreenScaffold(title = stringResource(R.string.tool_reply), onBack = onBack) {
        BodyText(stringResource(R.string.reply_guide_intro))
        GuideStep("1", stringResource(R.string.reply_guide_typed_title), stringResource(R.string.reply_guide_typed_body))
        GuideStep("2", stringResource(R.string.reply_guide_copied_title), stringResource(R.string.reply_guide_copied_body))
        GuideStep("3", stringResource(R.string.reply_guide_both_title), stringResource(R.string.reply_guide_both_body))
        SectionHeader(stringResource(R.string.reply_guide_try))
        if (!status.selected) ai.intentkey.ui.KeyboardSwitchCard()
        OutlinedTextField(
            value = practice,
            onValueChange = { practice = it.take(1000) },
            label = { Text(stringResource(R.string.reply_guide_field)) },
            placeholder = { Text(stringResource(R.string.reply_guide_field_hint)) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        BodyText(stringResource(R.string.reply_note), muted = true)
    }
}

@Composable
private fun GuideStep(number: String, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            number,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary).padding(top = 2.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Write for me in the app: a few words or a voice note become a message, email or letter. */
@Composable
fun WriteToolScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var instruction by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(ComposeKind.MESSAGE) }
    /** Once the user picks a kind, typing no longer changes it. */
    var kindChosen by rememberSaveable { mutableStateOf(false) }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ActionError?>(null) }
    val language = graph.settings.current.activeLanguage

    ScreenScaffold(title = stringResource(R.string.tool_write), onBack = onBack, snackbar = snackbar) {
        ConsentGate(stringResource(R.string.tools_consent_title), stringResource(R.string.tools_consent_body, processorName())) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BodyText(stringResource(R.string.write_tool_intro), muted = true)
                OutlinedTextField(
                    value = instruction,
                    onValueChange = {
                        instruction = it.take(1500)
                        if (!kindChosen) kind = ai.intentkey.core.action.ComposeHints.guessKind(instruction, "")
                    },
                    label = { Text(stringResource(R.string.write_tool_instruction)) },
                    placeholder = { Text(stringResource(R.string.write_tool_hint)) },
                    minLines = 3,
                    trailingIcon = { MicButton(language) { instruction = it; if (!kindChosen) kind = ai.intentkey.core.action.ComposeHints.guessKind(it, "") } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Chips(ComposeKind.entries.map { it to kindName(it) }, kind) { kind = it; kindChosen = true }
                Button(
                    enabled = instruction.isNotBlank() && !loading,
                    onClick = {
                        loading = true
                        error = null
                        scope.launch {
                            when (val outcome = graph.transforms.compose(ComposeRequest(instruction.trim(), kind))) {
                                is AssistOutcome.Success -> {
                                    subject = outcome.value.subject
                                    body = outcome.value.body
                                }
                                is AssistOutcome.Failure -> error = outcome.error
                            }
                            loading = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.write_tool_go)) }
                ResultState(loading, error)
                if (body.isNotEmpty()) {
                    if (subject.isNotEmpty()) ResultCard(subject, snackbar, label = stringResource(R.string.write_tool_subject))
                    ResultCard(
                        body,
                        snackbar,
                        saveAsNote = subject.ifEmpty { instruction.take(40) },
                        taskTitle = stringResource(R.string.workflow_send_title, subject.ifEmpty { instruction.lineSequence().first().take(60) }),
                        feature = "compose",
                    )
                    BodyText(stringResource(R.string.write_note), muted = true)
                }
            }
        }
    }
}

/** A short web answer with its sources listed apart from it. */
@Composable
fun WebAnswerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var sources by remember { mutableStateOf<List<ResearchSource>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ActionError?>(null) }

    ScreenScaffold(title = stringResource(R.string.tool_web), onBack = onBack, snackbar = snackbar) {
        ConsentGate(stringResource(R.string.tools_consent_title), stringResource(R.string.tools_consent_body, processorName())) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BodyText(stringResource(R.string.web_tool_intro), muted = true)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(300) },
                    label = { Text(stringResource(R.string.web_tool_question)) },
                    trailingIcon = { MicButton(graph.settings.current.activeLanguage) { query = it } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = query.trim().length >= 3 && !loading,
                    onClick = {
                        loading = true
                        error = null
                        scope.launch {
                            when (val outcome = graph.transforms.research(ResearchRequest(query.trim()))) {
                                is AssistOutcome.Success -> {
                                    answer = outcome.value.answer
                                    sources = outcome.value.sources
                                }
                                is AssistOutcome.Failure -> error = outcome.error
                            }
                            loading = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.web_tool_go)) }
                ResultState(loading, error)
                if (answer.isNotEmpty()) {
                    ResultCard(answer, snackbar, saveAsNote = query.take(40), taskTitle = query.take(120), feature = "research")
                    if (sources.isNotEmpty()) {
                        SectionHeader(stringResource(R.string.research_sources))
                        sources.forEach { source ->
                            Text(
                                "↗ " + source.title,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.fillMaxWidth().clickable { if (source.url.startsWith("https://")) context.openUrl(source.url) }.padding(vertical = 8.dp),
                            )
                        }
                    }
                    BodyText(stringResource(R.string.research_note), muted = true)
                }
            }
        }
    }
}

@Composable
internal fun ResultState(loading: Boolean, error: ActionError?) {
    if (loading) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.assistant_thinking))
        }
    }
    error?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}

/**
 * A result with Copy and Share, and optionally Save as note, Make task (a task titled [taskTitle]
 * with the result as its notes) and 👍/👎 for [feature].
 */
@Composable
internal fun ResultCard(
    text: String,
    snackbar: SnackbarHostState,
    label: String? = null,
    saveAsNote: String? = null,
    taskTitle: String? = null,
    feature: String? = null,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.ime_copied)
    val saved = stringResource(R.string.notes_saved)
    val thanks = stringResource(R.string.rating_thanks)
    var helpful by remember(text) { mutableStateOf<Boolean?>(null) }
    var makingTask by remember { mutableStateOf(false) }
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = if (label != null) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (feature != null) {
                    RatingButtons(helpful) { vote ->
                        helpful = vote
                        scope.launch { if (graph.transforms.rateAi(feature, vote)) snackbar.showSnackbar(thanks) }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (saveAsNote != null) {
                    IconButton(onClick = {
                        scope.launch {
                            graph.privateData.saveNote(PinnedClip(UUID.randomUUID().toString(), text, System.currentTimeMillis(), title = saveAsNote, tag = "template", pinned = false))
                            snackbar.showSnackbar(saved)
                        }
                    }) { Icon(Icons.Filled.StickyNote2, stringResource(R.string.notes_save)) }
                }
                if (taskTitle != null) {
                    IconButton(onClick = { makingTask = true }) { Icon(Icons.Filled.AddTask, stringResource(R.string.workflow_make_task)) }
                }
                IconButton(onClick = { copyText(context, text); scope.launch { snackbar.showSnackbar(copied) } }) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.action_copy)) }
                IconButton(onClick = { shareText(context, text) }) { Icon(Icons.Filled.Share, stringResource(R.string.action_share)) }
            }
        }
    }
    if (makingTask && taskTitle != null) {
        TaskSheet(
            existing = null,
            defaultDate = java.time.LocalDate.now(),
            prefill = ai.intentkey.core.action.PlannedTask(title = taskTitle.take(120), notes = text.take(300)),
            onDismiss = { makingTask = false },
        )
    }
}

/** 👍/👎 on an AI result. Only the vote and the feature name are sent, never the text. */
@Composable
internal fun RatingButtons(helpful: Boolean?, onRate: (Boolean) -> Unit) {
    Row {
        IconButton(onClick = { onRate(true) }) {
            Icon(
                if (helpful == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                stringResource(if (helpful == true) R.string.rating_helpful_selected else R.string.rating_helpful),
                Modifier.size(18.dp),
                tint = if (helpful == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onRate(false) }) {
            Icon(
                if (helpful == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                stringResource(if (helpful == false) R.string.rating_not_helpful_selected else R.string.rating_not_helpful),
                Modifier.size(18.dp),
                tint = if (helpful == false) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun <T> Chips(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) }) }
    }
}

internal fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("IntentKey", text))
}

internal fun shareText(context: Context, text: String) {
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
}

internal fun pasteFrom(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()

@Composable
private fun kindName(kind: ComposeKind) = stringResource(
    when (kind) {
        ComposeKind.MESSAGE -> R.string.write_kind_message
        ComposeKind.EMAIL -> R.string.write_kind_email
        ComposeKind.LEAVE -> R.string.write_kind_leave
        ComposeKind.APPLICATION -> R.string.write_kind_application
        ComposeKind.FOLLOW_UP -> R.string.write_kind_follow_up
        ComposeKind.APOLOGY -> R.string.write_kind_apology
        ComposeKind.THANKS -> R.string.write_kind_thanks
        ComposeKind.QUOTATION -> R.string.write_kind_quotation
    },
)
