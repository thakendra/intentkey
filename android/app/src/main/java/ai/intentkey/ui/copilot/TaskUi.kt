package ai.intentkey.ui.copilot

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.PlanRequest
import ai.intentkey.core.action.PlannedTask
import ai.intentkey.core.planner.DayStats
import ai.intentkey.core.planner.Planner
import ai.intentkey.core.planner.Task
import ai.intentkey.core.planner.TaskCategory
import ai.intentkey.ime.ui.errorMessage
import ai.intentkey.net.ActionError
import ai.intentkey.net.AssistOutcome
import ai.intentkey.planner.Reminders
import ai.intentkey.planner.addToPhoneCalendar
import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Category accents; the category is also named in text, so color is never the only signal. */
@Composable
fun categoryColor(category: TaskCategory): Color = when (category) {
    TaskCategory.WORK -> MaterialTheme.colorScheme.primary
    TaskCategory.PERSONAL -> MaterialTheme.colorScheme.tertiary
}

@Composable
fun categoryLabel(category: TaskCategory): String = stringResource(
    when (category) {
        TaskCategory.WORK -> R.string.task_category_work
        TaskCategory.PERSONAL -> R.string.task_category_personal
    },
)

fun formatTime(time: LocalTime): String = time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
fun formatDay(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> stringResource(R.string.task_today)
    today.plusDays(1) -> stringResource(R.string.task_tomorrow)
    else -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
}

/** One task: a category bar, the title, its time and a check button. */
@Composable
fun TaskRow(task: Task, onToggle: () -> Unit, onOpen: () -> Unit, showDay: Boolean = false) {
    val done = stringResource(if (task.done) R.string.task_mark_open else R.string.task_mark_done)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.task_edit), onClick = onOpen),
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(40.dp).clip(RoundedCornerShape(2.dp)).background(categoryColor(task.category)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (task.done) TextDecoration.LineThrough else null,
                    color = if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val parts = buildList {
                    if (showDay) task.localDate?.let { add(formatDay(it)) }
                    add(task.localTime?.let(::formatTime) ?: stringResource(R.string.task_any_time))
                    add(categoryLabel(task.category))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (task.remind && task.localTime != null && !task.done) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.NotificationsActive, stringResource(R.string.task_reminder_on), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            IconButton(onClick = onToggle, modifier = Modifier.semantics { contentDescription = done }) {
                Icon(
                    if (task.done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (task.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/** Done / left as a ring, with the numbers in text beside it. */
@Composable
fun ProgressCard(stats: DayStats) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val doneColor = MaterialTheme.colorScheme.primary
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(64.dp)) {
                val stroke = 9.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(track, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                if (stats.total > 0) drawArc(doneColor, -90f, 360f * stats.progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Spacer(Modifier.width(20.dp))
            Stat(stats.done.toString(), stringResource(R.string.task_stat_done), doneColor, Modifier.weight(1f))
            Stat(stats.left.toString(), stringResource(R.string.task_stat_left), MaterialTheme.colorScheme.outline, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(value: String, label: String, dot: Color, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Speech to text with the phone's own recognizer; nothing is recorded by IntentKey. */
@Composable
fun rememberSpeechInput(language: String, onText: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
    }
    val context = LocalContext.current
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (language == "ne") "ne-NP" else language)
        runCatching { launcher.launch(intent) }.onFailure {
            android.widget.Toast.makeText(context, R.string.speech_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun MicButton(language: String, onText: (String) -> Unit) {
    val listen = rememberSpeechInput(language, onText)
    IconButton(onClick = listen) { Icon(Icons.Filled.Mic, stringResource(R.string.speech_speak)) }
}

/** Asks for the notification permission (Android 13+) the first time a reminder is turned on. */
@Composable
fun rememberNotificationPermission(): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val context = LocalContext.current
    return {
        if (Build.VERSION.SDK_INT >= 33 && !Reminders.canNotify(context)) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * Add or edit a task. "Describe it" fills the fields with AI from a sentence like "Breakfast with
 * Alice tomorrow 9:30"; everything can also be set by hand, with no network. [prefill] starts a new
 * task from an AI result or a note; [onAskAssistant] lets an existing task be taken to the assistant.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskSheet(
    existing: Task?,
    defaultDate: LocalDate?,
    onDismiss: () -> Unit,
    prefill: PlannedTask? = null,
    onAskAssistant: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val askPermission = rememberNotificationPermission()
    var describe by remember { mutableStateOf("") }
    var title by remember { mutableStateOf(existing?.title ?: prefill?.title.orEmpty()) }
    var date by remember { mutableStateOf(existing?.localDate ?: if (existing == null) defaultDate else null) }
    var time by remember { mutableStateOf(existing?.localTime) }
    var category by remember { mutableStateOf(existing?.category ?: TaskCategory.PERSONAL) }
    var remind by remember { mutableStateOf(existing?.remind ?: true) }
    var notes by remember { mutableStateOf(existing?.notes ?: prefill?.notes.orEmpty()) }
    var filling by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ActionError?>(null) }
    var extra by remember { mutableStateOf<List<PlannedTask>>(emptyList()) }
    val today = LocalDate.now()

    fun fill(planned: PlannedTask) {
        val task = Planner.fromPlanned(planned, "", 0)
        title = task.title
        date = task.localDate ?: date
        time = task.localTime
        category = task.category
        if (task.notes.isNotBlank()) notes = task.notes
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(if (existing == null) R.string.task_new else R.string.task_edit), style = MaterialTheme.typography.titleLarge)
            if (existing == null) {
                OutlinedTextField(
                    value = describe,
                    onValueChange = { describe = it.take(300) },
                    label = { Text(stringResource(R.string.task_describe)) },
                    placeholder = { Text(stringResource(R.string.task_describe_hint)) },
                    trailingIcon = { MicButton(graph.settings.current.activeLanguage) { describe = it } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        enabled = describe.isNotBlank() && !filling,
                        onClick = {
                            filling = true
                            error = null
                            scope.launch {
                                when (val outcome = graph.transforms.plan(PlanRequest(describe.trim(), today.toString()))) {
                                    is AssistOutcome.Success -> {
                                        val tasks = outcome.value.tasks
                                        if (tasks.isEmpty()) error = ActionError.NothingToEdit else fill(tasks.first())
                                        extra = tasks.drop(1)
                                    }
                                    is AssistOutcome.Failure -> error = outcome.error
                                }
                                filling = false
                            }
                        },
                    ) {
                        if (filling) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.task_fill_ai))
                    }
                }
                error?.let { Text(if (it == ActionError.NothingToEdit) stringResource(R.string.task_fill_nothing) else errorMessage(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (extra.isNotEmpty()) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            graph.taskService.addPlanned(extra, remind)
                            extra = emptyList()
                        }
                    }) { Text(stringResource(R.string.task_add_more, extra.size)) }
                }
            }
            OutlinedTextField(value = title, onValueChange = { title = it.take(120) }, label = { Text(stringResource(R.string.task_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = date == today, onClick = { date = today }, label = { Text(stringResource(R.string.task_today)) })
                FilterChip(selected = date == today.plusDays(1), onClick = { date = today.plusDays(1) }, label = { Text(stringResource(R.string.task_tomorrow)) })
                val picked = date != null && date != today && date != today.plusDays(1)
                FilterChip(
                    selected = picked,
                    onClick = {
                        val d = date ?: today
                        DatePickerDialog(context, { _, y, m, day -> date = LocalDate.of(y, m + 1, day) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                    },
                    label = { Text(if (picked) date!!.format(DateTimeFormatter.ofPattern("d MMM")) else stringResource(R.string.task_pick_date)) },
                )
                FilterChip(selected = date == null, onClick = { date = null; time = null }, label = { Text(stringResource(R.string.task_no_date)) })
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = time == null, onClick = { time = null }, label = { Text(stringResource(R.string.task_any_time)) })
                FilterChip(
                    selected = time != null,
                    enabled = date != null,
                    onClick = {
                        val t = time ?: LocalTime.now().plusHours(1).withMinute(0)
                        TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m) }, t.hour, t.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                    },
                    label = { Text(time?.let(::formatTime) ?: stringResource(R.string.task_pick_time)) },
                )
                Spacer(Modifier.width(8.dp))
                TaskCategory.entries.forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text(categoryLabel(c)) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.task_remind), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.task_remind_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = remind, enabled = time != null && date != null, onCheckedChange = { remind = it; if (it) askPermission() })
            }
            OutlinedTextField(value = notes, onValueChange = { notes = it.take(300) }, label = { Text(stringResource(R.string.task_notes)) }, minLines = 2, modifier = Modifier.fillMaxWidth())
            if (existing != null && onAskAssistant != null) {
                OutlinedButton(onClick = {
                    val whenText = listOfNotNull(
                        existing.localDate?.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
                        existing.localTime?.let(::formatTime),
                    ).joinToString(" ")
                    val prompt = buildList {
                        add(context.getString(R.string.task_ask_prompt, existing.title))
                        if (whenText.isNotEmpty()) add(context.getString(R.string.task_ask_when, whenText))
                        if (existing.notes.isNotBlank()) add(context.getString(R.string.task_ask_notes, existing.notes))
                    }.joinToString("\n")
                    onAskAssistant(prompt)
                    onDismiss()
                }) {
                    Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.workflow_ask_assistant))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (existing != null) {
                    TextButton(onClick = { scope.launch { graph.taskService.delete(existing.id); onDismiss() } }) {
                        Text(stringResource(R.string.task_delete), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { addToPhoneCalendar(context, existing) }) { Text(stringResource(R.string.task_phone_calendar)) }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val task = Task(
                            id = existing?.id ?: graph.taskService.newId(),
                            title = title.trim(),
                            date = date?.toString(),
                            time = if (date != null) time?.let { "%02d:%02d".format(it.hour, it.minute) } else null,
                            notes = notes.trim(),
                            category = category,
                            done = existing?.done ?: false,
                            remind = remind && date != null && time != null,
                            createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                        )
                        if (task.remind) askPermission()
                        scope.launch { graph.taskService.save(task); onDismiss() }
                    },
                ) { Text(stringResource(R.string.task_save)) }
            }
        }
    }
}

/** A suggested task from the assistant or the keyboard, with Add. */
@Composable
fun SuggestedTaskCard(task: PlannedTask, added: Boolean, onAdd: () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.titleSmall)
                val day = task.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { formatDay(it) }
                val time = task.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }?.let(::formatTime)
                Text(listOfNotNull(day, time).ifEmpty { listOf(stringResource(R.string.task_no_date)) }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            if (added) {
                Text(stringResource(R.string.task_added), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp))
            } else {
                TextButton(onClick = onAdd) { Text(stringResource(R.string.task_add)) }
            }
        }
    }
}

/** Online features ask once, at the point of need, with the processor named. */
@Composable
fun ConsentGate(title: String, body: String, content: @Composable () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    if (data != null && data?.cloudConsent == null) {
        ai.intentkey.ui.components.InfoCard(title = title, body = body, icon = Icons.Filled.AutoAwesome) {
            Button(onClick = {
                scope.launch {
                    val version = graph.privateData.current.serviceConfig?.processing?.policyVersion ?: "2026-10-24"
                    graph.privateData.grantConsent(version, System.currentTimeMillis())
                }
            }) { Text(stringResource(R.string.ime_consent_allow)) }
        }
    } else {
        content()
    }
}

@Composable
fun processorName(): String {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    return data?.serviceConfig?.processing?.processors?.firstOrNull()?.substringBefore(",") ?: stringResource(R.string.processor_default)
}

/** Small round icon tile used on Home's tool grid. */
@Composable
fun ToolTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
