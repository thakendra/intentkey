package ai.intentkey.ui.settings

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.GlossaryItem
import ai.intentkey.core.action.OnlineActionsPolicy
import ai.intentkey.core.register.CulturalRegisters
import ai.intentkey.core.shortcuts.Phrase
import ai.intentkey.core.shortcuts.PhraseExpander
import ai.intentkey.core.shortcuts.Shortcut
import ai.intentkey.data.AppStyleRule
import ai.intentkey.net.TransformRepository
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.components.SwitchRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
private fun DeletableRow(title: String, subtitle: String?, deleteLabel: String, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = deleteLabel) }
    }
}

/** Phrase library and shortcuts. Local only; shortcuts are offered in the strip, never auto-expanded. */
@Composable
fun PhrasesScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val phrases = data?.phrases.orEmpty()
    val shortcuts = data?.shortcuts.orEmpty()
    var title by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var trigger by rememberSaveable { mutableStateOf("") }
    var expansion by rememberSaveable { mutableStateOf("") }

    ScreenScaffold(title = stringResource(R.string.tools_phrases), onBack = onBack) {
        BodyText(stringResource(R.string.phrases_screen_body), muted = true)
        SectionHeader(stringResource(R.string.phrases_yours))
        phrases.forEach { phrase ->
            DeletableRow(phrase.title, phrase.text, stringResource(R.string.dictionary_remove, phrase.title)) {
                scope.launch { graph.privateData.setPhrases(phrases - phrase) }
            }
        }
        OutlinedTextField(title, { title = it.take(60) }, label = { Text(stringResource(R.string.phrases_title_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(text, { text = it.take(1000) }, label = { Text(stringResource(R.string.phrases_text_hint)) }, minLines = 2, modifier = Modifier.fillMaxWidth())
        BodyText(stringResource(R.string.phrases_variables), muted = true)
        Button(
            onClick = {
                scope.launch { graph.privateData.setPhrases(phrases + Phrase(UUID.randomUUID().toString(), title.trim(), text.trim())) }
                title = ""; text = ""
            },
            enabled = title.isNotBlank() && text.isNotBlank(),
        ) { Text(stringResource(R.string.phrases_add)) }

        SectionHeader(stringResource(R.string.shortcuts_title))
        BodyText(stringResource(R.string.shortcuts_body), muted = true)
        shortcuts.forEach { shortcut ->
            DeletableRow(shortcut.trigger, shortcut.expansion, stringResource(R.string.dictionary_remove, shortcut.trigger)) {
                scope.launch { graph.privateData.setShortcuts(shortcuts - shortcut) }
            }
        }
        OutlinedTextField(trigger, { trigger = it.take(24).trim() }, label = { Text(stringResource(R.string.shortcuts_trigger)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(expansion, { expansion = it.take(500) }, label = { Text(stringResource(R.string.shortcuts_expansion)) }, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                scope.launch { graph.privateData.setShortcuts(shortcuts.filter { !it.trigger.equals(trigger, true) } + Shortcut(trigger, expansion.trim())) }
                trigger = ""; expansion = ""
            },
            enabled = PhraseExpander.isValidTrigger(trigger) && expansion.isNotBlank(),
        ) { Text(stringResource(R.string.shortcuts_add)) }
    }
}

/** Terminology glossary that rewrite and translation actions respect. */
@Composable
fun GlossaryScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val items = data?.glossary.orEmpty()
    var term by rememberSaveable { mutableStateOf("") }
    var preferred by rememberSaveable { mutableStateOf("") }
    var keep by rememberSaveable { mutableStateOf(true) }
    val keepLabel = stringResource(R.string.glossary_keep)

    ScreenScaffold(title = stringResource(R.string.glossary_title), onBack = onBack) {
        BodyText(stringResource(R.string.glossary_screen_body), muted = true)
        items.forEach { item ->
            DeletableRow(item.term, if (item.keepAsIs) keepLabel else "→ " + item.preferred.orEmpty(), stringResource(R.string.dictionary_remove, item.term)) {
                scope.launch { graph.privateData.setGlossary(items - item) }
            }
        }
        OutlinedTextField(term, { term = it.take(80) }, label = { Text(stringResource(R.string.glossary_term)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SwitchRow(keepLabel, keep, { keep = it })
        if (!keep) OutlinedTextField(preferred, { preferred = it.take(120) }, label = { Text(stringResource(R.string.glossary_preferred)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                scope.launch { graph.privateData.setGlossary(items.filter { it.term != term.trim() } + GlossaryItem(term.trim(), keep, preferred.trim().takeIf { !keep && it.isNotEmpty() })) }
                term = ""; preferred = ""; keep = true
            },
            enabled = term.isNotBlank() && (keep || preferred.isNotBlank()),
        ) { Text(stringResource(R.string.glossary_add)) }
    }
}

/** Cross-App Style Memory rules: per app (added from the keyboard) or per kind of field. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppStylesScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val rules = data?.appStyles.orEmpty()
    val profiles = data?.profiles.orEmpty()
    val fieldKinds = listOf(
        "field:email" to stringResource(R.string.styles_field_email),
        "field:short" to stringResource(R.string.styles_field_short),
        "field:long" to stringResource(R.string.styles_field_long),
    )
    ScreenScaffold(title = stringResource(R.string.styles_title), onBack = onBack) {
        BodyText(stringResource(R.string.styles_body), muted = true)
        if (rules.isEmpty()) BodyText(stringResource(R.string.styles_empty))
        rules.forEach { rule ->
            InfoCard(title = rule.label) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(rule.profileId == null, { scope.launch { graph.privateData.saveAppStyle(rule.copy(profileId = null)) } }, label = { Text(stringResource(R.string.app_style_default)) })
                    profiles.forEach { p ->
                        FilterChip(rule.profileId == p.id, { scope.launch { graph.privateData.saveAppStyle(rule.copy(profileId = p.id)) } }, label = { Text(p.name) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(rule.registerId == null, { scope.launch { graph.privateData.saveAppStyle(rule.copy(registerId = null)) } }, label = { Text(stringResource(R.string.register_none)) })
                    CulturalRegisters.all.filter { it.language in setOf("en", "es", "fr", "de") }.forEach { r ->
                        FilterChip(rule.registerId == r.id, { scope.launch { graph.privateData.saveAppStyle(rule.copy(registerId = r.id)) } }, label = { Text("${r.label} (${r.language})") })
                    }
                }
                OutlinedButton(onClick = { scope.launch { graph.privateData.deleteAppStyle(rule.key) } }) { Text(stringResource(R.string.action_delete)) }
            }
        }
        SectionHeader(stringResource(R.string.styles_add_field))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fieldKinds.filter { (key, _) -> rules.none { it.key == key } }.forEach { (key, label) ->
                OutlinedButton(onClick = { scope.launch { graph.privateData.saveAppStyle(AppStyleRule(key, label)) } }) { Text(label) }
            }
        }
    }
}

/** Team and education editions: join with a code; see exactly what an administrator can and cannot see. */
@Composable
fun OrganizationScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val managed by graph.managed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var code by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val invalid = stringResource(R.string.org_invalid_code)
    val offline = stringResource(R.string.org_unreachable)
    val left = stringResource(R.string.org_left)
    val org = data?.org

    ScreenScaffold(title = stringResource(R.string.org_title), onBack = onBack, snackbar = snackbar) {
        InfoCard(title = stringResource(R.string.org_boundary_title), body = stringResource(R.string.org_boundary_body), icon = Icons.Filled.Groups)
        if (managed.isManaged) BodyText(stringResource(R.string.org_managed), muted = true)
        if (org == null) {
            BodyText(stringResource(R.string.org_join_body))
            OutlinedTextField(code, { code = it.uppercase().take(20) }, label = { Text(stringResource(R.string.org_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        when (graph.transforms.joinOrg(code.trim())) {
                            is TransformRepository.OrgResult.Joined -> code = ""
                            TransformRepository.OrgResult.InvalidCode -> snackbar.showSnackbar(invalid)
                            TransformRepository.OrgResult.Unreachable -> snackbar.showSnackbar(offline)
                        }
                        busy = false
                    }
                },
                enabled = code.length >= 4 && !busy,
            ) { Text(stringResource(R.string.org_join)) }
        } else {
            SectionHeader(org.name)
            val policy = org.policy
            BodyText(stringResource(R.string.org_policy_phrases, policy.phrases.size))
            BodyText(stringResource(R.string.org_policy_tones, policy.toneGuides.size))
            BodyText(
                if (policy.allowedLanguages.isEmpty()) stringResource(R.string.org_policy_languages_all)
                else stringResource(R.string.org_policy_languages, policy.allowedLanguages.joinToString(", ")),
            )
            BodyText(stringResource(if (policy.onlineActions == OnlineActionsPolicy.DISABLED) R.string.org_policy_online_off else R.string.org_policy_online_on))
            if (policy.zeroTraceRequired) BodyText(stringResource(R.string.org_policy_zero_trace))
            policy.dataResidency?.let { BodyText(stringResource(R.string.org_policy_residency, it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { graph.transforms.refreshOrg() } }) { Text(stringResource(R.string.org_refresh)) }
                if (managed.joinCode == null) {
                    OutlinedButton(onClick = {
                        scope.launch { snackbar.showSnackbar(if (graph.transforms.leaveOrg()) left else offline) }
                    }) { Text(stringResource(R.string.org_leave)) }
                }
            }
        }
    }
}
