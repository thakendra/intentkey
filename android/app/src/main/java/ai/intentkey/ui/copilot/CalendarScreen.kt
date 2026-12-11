package ai.intentkey.ui.copilot

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.planner.Planner
import ai.intentkey.core.planner.Task
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Calendar: a week at a time, the selected day's tasks in time order, and tasks without a day. */
@Composable
fun CalendarScreen(bottomBar: @Composable () -> Unit, onOpenAssistant: () -> Unit = {}) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var selectedText by rememberSaveable { mutableStateOf(today.toString()) }
    val selected = LocalDate.parse(selectedText)
    var editing by remember { mutableStateOf<Task?>(null) }
    var adding by remember { mutableStateOf(false) }
    val tasks = data?.tasks.orEmpty()
    val week = Planner.week(selected)
    val busy = Planner.daysWithTasks(tasks, week)

    ScreenScaffold(
        title = stringResource(R.string.calendar_title),
        bottomBar = bottomBar,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(stringResource(R.string.task_add_fab)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        actions = {
            if (selected != today) TextButton(onClick = { selectedText = today.toString() }) { Text(stringResource(R.string.task_today)) }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { selectedText = selected.minusWeeks(1).toString() }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.calendar_previous_week))
            }
            Text(
                selected.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { selectedText = selected.plusWeeks(1).toString() }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.calendar_next_week))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            week.forEach { day -> DayCell(day, day == selected, day == today, day in busy) { selectedText = day.toString() } }
        }

        SectionHeader(formatDay(selected, today) + if (selected != today && selected != today.plusDays(1)) "" else " · " + selected.format(DateTimeFormatter.ofPattern("d MMM")))
        val dayTasks = Planner.forDay(tasks, selected)
        if (dayTasks.isEmpty()) {
            InfoCard(title = stringResource(R.string.calendar_empty), icon = Icons.Filled.EventAvailable)
        } else {
            dayTasks.forEach { task ->
                TaskRow(task, onToggle = { scope.launch { graph.taskService.setDone(task.id, !task.done) } }, onOpen = { editing = task })
            }
        }
        val someday = Planner.someday(tasks)
        if (someday.isNotEmpty()) {
            SectionHeader(stringResource(R.string.calendar_someday))
            someday.forEach { task ->
                TaskRow(task, onToggle = { scope.launch { graph.taskService.setDone(task.id, !task.done) } }, onOpen = { editing = task })
            }
        }
        Spacer(Modifier.height(72.dp))
    }

    if (adding) TaskSheet(existing = null, defaultDate = selected, onDismiss = { adding = false })
    editing?.let {
        TaskSheet(existing = it, defaultDate = selected, onDismiss = { editing = null }, onAskAssistant = { prompt -> graph.assistant.queue(prompt); onOpenAssistant() })
    }
}

@Composable
private fun DayCell(day: LocalDate, selected: Boolean, today: Boolean, busy: Boolean, onClick: () -> Unit) {
    val name = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    val description = day.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + if (busy) ", " + stringResource(R.string.calendar_has_tasks) else ""
    Column(
        Modifier
            .clip(CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                this.selected = selected
            }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    when {
                        selected -> MaterialTheme.colorScheme.onSurface
                        today -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.dayOfMonth.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected || today) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (busy) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Transparent))
    }
    Spacer(Modifier.width(0.dp))
}
