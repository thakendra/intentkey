package ai.intentkey.ui.home

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.lang.LanguageCatalog
import ai.intentkey.core.planner.Planner
import ai.intentkey.core.planner.Task
import ai.intentkey.core.planner.TaskCategory
import ai.intentkey.ui.Routes
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.NavRow
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.copilot.ProgressCard
import ai.intentkey.ui.copilot.TaskRow
import ai.intentkey.ui.copilot.TaskSheet
import ai.intentkey.ui.copilot.ToolTile
import ai.intentkey.ui.editor.EditorActivity
import ai.intentkey.ui.rememberKeyboardStatus
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Home: today's plan first (tasks, progress, quick add), then the AI tools, then keyboard status.
 * Everything here stays on the phone until the user runs an online tool.
 */
@Composable
fun HomeScreen(
    bottomBar: @Composable () -> Unit,
    onFinishSetup: () -> Unit,
    onTryKeyboard: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenSubscription: () -> Unit,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val status = rememberKeyboardStatus()
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf<TaskCategory?>(null) }
    var editing by remember { mutableStateOf<Task?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        graph.transforms.refreshConfig()
        graph.transforms.refreshUsage()
    }
    val usage by graph.transforms.usage.collectAsStateWithLifecycle()
    var offerHidden by remember { mutableStateOf(graph.usage.offerHidden) }
    val today = LocalDate.now()

    ScreenScaffold(
        title = stringResource(greeting()),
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
    ) {
        Text(today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (!status.selected) ai.intentkey.ui.KeyboardSwitchCard()

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(stringResource(R.string.task_all)) })
            FilterChip(selected = filter == TaskCategory.PERSONAL, onClick = { filter = TaskCategory.PERSONAL }, label = { Text(stringResource(R.string.task_category_personal)) })
            FilterChip(selected = filter == TaskCategory.WORK, onClick = { filter = TaskCategory.WORK }, label = { Text(stringResource(R.string.task_category_work)) })
        }

        val todays = Planner.forDay(data?.tasks.orEmpty(), today, filter)
        val stats = Planner.stats(todays)
        Text(
            if (stats.total == 0) stringResource(R.string.home_no_tasks_title) else androidx.compose.ui.res.pluralStringResource(R.plurals.home_tasks_today, stats.total, stats.total),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (stats.total > 0) {
            ProgressCard(stats)
            todays.forEach { task ->
                TaskRow(task, onToggle = { scope.launch { graph.taskService.setDone(task.id, !task.done) } }, onOpen = { editing = task })
            }
        } else {
            InfoCard(title = stringResource(R.string.home_no_tasks_body), icon = Icons.Filled.AutoAwesome) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { adding = true }) { Text(stringResource(R.string.task_add_fab)) }
                    OutlinedButton(onClick = {
                        graph.assistant.queue(context.getString(R.string.assistant_prompt_plan_day))
                        onOpen(Routes.ASSISTANT)
                    }) {
                        Text(stringResource(R.string.home_plan_with_ai))
                    }
                }
            }
        }

        // Pro offer: shown only to the small group the service picked for a price test.
        val offer = usage?.offer
        if (offer != null && usage?.plan != "plus" && BuildConfig.ENABLE_SUBSCRIPTIONS && !offerHidden) {
            LaunchedEffect(offer.variant) { graph.usage.offerShown() }
            val plusActions = data?.serviceConfig?.plusDailyActions ?: 500
            InfoCard(
                title = stringResource(if (offer.variant == "B") R.string.offer_title_b else R.string.offer_title_a),
                body = stringResource(R.string.offer_body, plusActions),
                icon = Icons.Filled.Star,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        graph.usage.offerTapped()
                        onOpen(Routes.subscription(offer.productId))
                    }) { Text(stringResource(R.string.offer_see)) }
                    TextButton(onClick = { graph.usage.dismissOffer(); offerHidden = true }) { Text(stringResource(R.string.offer_not_now)) }
                }
            }
        }

        SectionHeader(stringResource(R.string.home_tools))
        val tools = listOf(
            Triple(Icons.Filled.AutoAwesome, R.string.tool_assistant, Routes.ASSISTANT),
            Triple(Icons.Filled.Forum, R.string.tool_reply, Routes.TOOL_REPLY),
            Triple(Icons.Filled.EditNote, R.string.tool_write, Routes.TOOL_WRITE),
            Triple(Icons.Filled.StickyNote2, R.string.tool_notes, Routes.NOTES),
            Triple(Icons.Filled.Image, R.string.tool_images, Routes.IMAGES),
            Triple(Icons.Filled.School, R.string.tool_study, Routes.STUDY),
            Triple(Icons.Filled.TravelExplore, R.string.tool_web, Routes.TOOL_WEB),
            Triple(Icons.Filled.Palette, R.string.tool_theme_ai, Routes.THEME_AI),
        )
        val colors = listOf(
            MaterialTheme.colorScheme.primary, Color(0xFF0F9D7A), Color(0xFF7C4DFF), Color(0xFFF2A100),
            Color(0xFFE91E63), Color(0xFF2E7D32), Color(0xFF0277BD), Color(0xFFB8860B),
        )
        tools.chunked(4).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth()) {
                items.forEachIndexed { i, (icon, label, route) ->
                    ToolTile(icon, stringResource(label), colors[row * 4 + i], Modifier.weight(1f)) { onOpen(route) }
                }
            }
        }

        // Opt-in usage counts, asked once, after setup, with what is and isn't sent.
        if (data != null && data?.shareUsage == false && data?.usagePromptAnswered == false && settings?.onboardingComplete == true) {
            InfoCard(title = stringResource(R.string.usage_prompt_title), body = stringResource(R.string.usage_prompt_body), icon = Icons.Filled.Insights) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch { graph.privateData.setShareUsage(true) }
                    }) { Text(stringResource(R.string.usage_prompt_yes)) }
                    TextButton(onClick = { scope.launch { graph.privateData.dismissUsagePrompt() } }) { Text(stringResource(R.string.usage_prompt_no)) }
                }
            }
        }

        SectionHeader(stringResource(R.string.home_keyboard))
        NavRow(
            title = stringResource(if (status.selected) R.string.home_status_ready else R.string.home_finish_setup),
            subtitle = stringResource(R.string.home_try),
            icon = Icons.Filled.Keyboard,
            onClick = if (status.selected) onTryKeyboard else onFinishSetup,
        )
        val private = data
        val online = private?.onlineActionsOn == true
        NavRow(
            title = stringResource(if (online) R.string.home_online_on else R.string.home_online_off),
            subtitle = private?.quota?.takeIf { online }?.let { stringResource(R.string.home_quota, it.remaining, it.limit) },
            icon = if (online) Icons.Filled.Cloud else Icons.Filled.CloudOff,
            onClick = { onOpen(if (online) Routes.USAGE else Routes.PRIVACY) },
        )
        val languageNames = settings?.enabledLanguages?.mapNotNull { LanguageCatalog.byCode(it)?.nativeName }?.joinToString(", ").orEmpty()
        NavRow(title = stringResource(R.string.home_languages, languageNames), icon = Icons.Filled.Language, onClick = { onOpen(Routes.LANGUAGES) })
        NavRow(
            title = stringResource(R.string.home_editor_title),
            subtitle = stringResource(R.string.home_editor_body),
            icon = Icons.Filled.EditNote,
            onClick = { context.startActivity(Intent(context, EditorActivity::class.java)) },
        )
        if (BuildConfig.ENABLE_SUBSCRIPTIONS) {
            NavRow(title = stringResource(R.string.sub_title), icon = Icons.Filled.Star, onClick = onOpenSubscription)
        }
        Text(
            stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(bottom = 72.dp),
        )
    }

    if (adding) TaskSheet(existing = null, defaultDate = today, onDismiss = { adding = false })
    editing?.let { task ->
        TaskSheet(existing = task, defaultDate = today, onDismiss = { editing = null }, onAskAssistant = { prompt -> graph.assistant.queue(prompt); onOpen(Routes.ASSISTANT) })
    }
}

private fun greeting(): Int = when (LocalTime.now().hour) {
    in 4..11 -> R.string.home_greeting_morning
    in 12..16 -> R.string.home_greeting_afternoon
    in 17..21 -> R.string.home_greeting_evening
    else -> R.string.home_greeting_night
}
