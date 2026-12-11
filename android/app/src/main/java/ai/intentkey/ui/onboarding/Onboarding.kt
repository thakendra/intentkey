package ai.intentkey.ui.onboarding

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.VoiceTraits
import ai.intentkey.core.lang.LanguageCatalog
import ai.intentkey.core.voice.VoiceExamples
import ai.intentkey.ime.PracticeTransformer
import ai.intentkey.ui.KeyboardSetup
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.StatusLine
import ai.intentkey.ui.components.SwitchRow
import ai.intentkey.ui.openUrl
import ai.intentkey.ui.rememberKeyboardStatus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun WelcomeScreen(onSetup: () -> Unit, onExplore: () -> Unit, onPrivacy: () -> Unit, onLanguages: () -> Unit) {
    ScreenScaffold(title = stringResource(R.string.app_name)) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium)
        BodyText(stringResource(R.string.welcome_body))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.welcome_example_before_label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.welcome_example_before), style = MaterialTheme.typography.bodyLarge)
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(stringResource(R.string.welcome_example_after_label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.welcome_example_after), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Button(onClick = onSetup, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.welcome_setup)) }
        OutlinedButton(onClick = onExplore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.welcome_explore)) }
        TextButton(onClick = onPrivacy) { Text(stringResource(R.string.welcome_privacy_link)) }
        TextButton(onClick = onLanguages) { Text(stringResource(R.string.welcome_languages_link)) }
    }
}

@Composable
fun HowItWorksScreen(onBack: () -> Unit, onContinue: () -> Unit) {
    ScreenScaffold(title = stringResource(R.string.how_title), onBack = onBack) {
        InfoCard(stringResource(R.string.how_1_title), stringResource(R.string.how_1_body), Icons.Filled.Keyboard)
        InfoCard(stringResource(R.string.how_2_title), stringResource(R.string.how_2_body), Icons.Filled.Edit)
        InfoCard(stringResource(R.string.how_3_title), stringResource(R.string.how_3_body), Icons.Filled.Preview)
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.action_continue)) }
    }
}

@Composable
fun LanguagesSetupScreen(onBack: () -> Unit, onContinue: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    var selected by rememberSaveable(settings != null) { mutableStateOf(settings?.enabledLanguages ?: listOf("en")) }
    var query by rememberSaveable { mutableStateOf("") }
    ScreenScaffold(title = stringResource(R.string.lang_title), onBack = onBack) {
        BodyText(stringResource(R.string.lang_body))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.lang_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val visible = LanguageCatalog.all.filter {
            query.isBlank() || it.englishName.contains(query, ignoreCase = true) || it.nativeName.contains(query, ignoreCase = true)
        }
        visible.forEach { language ->
            val checked = language.code in selected
            val primary = selected.firstOrNull() == language.code
            val primaryLabel = stringResource(R.string.lang_primary)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .toggleable(value = checked, role = Role.Checkbox) { on ->
                        selected = if (on) selected + language.code else (selected - language.code).ifEmpty { selected }
                    }
                    .semantics { if (primary) stateDescription = primaryLabel },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(language.nativeName, style = MaterialTheme.typography.bodyLarge)
                    Text(language.englishName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (primary) Text(primaryLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        BodyText(stringResource(R.string.languages_included), muted = true)
        Button(
            onClick = {
                graph.settings.launchUpdate { it.copy(enabledLanguages = selected, activeLanguage = selected.first()) }
                onContinue()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_continue)) }
    }
}

@Composable
fun VoiceIntroScreen(onBack: () -> Unit, onSetup: () -> Unit, onLater: () -> Unit) {
    ScreenScaffold(title = stringResource(R.string.voice_intro_title), onBack = onBack) {
        BodyText(stringResource(R.string.voice_intro_body))
        Button(onClick = onSetup, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.voice_intro_setup)) }
        OutlinedButton(onClick = onLater, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.action_later)) }
    }
}

@Composable
fun VoiceBuilderScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val scope = rememberCoroutineScope()
    var traits by remember { mutableStateOf(graph.privateData.current.voice) }
    ScreenScaffold(title = stringResource(R.string.voice_section), onBack = onBack) {
        VoiceEditor(traits) { traits = it }
        Button(
            onClick = {
                scope.launch {
                    graph.privateData.setVoice(traits, enabled = true)
                    onDone()
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_save)) }
        OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.action_skip)) }
    }
}

/** Trait sliders with a live, locally generated example. Shared with the Voice tab. */
@Composable
fun VoiceEditor(traits: VoiceTraits, onChange: (VoiceTraits) -> Unit) {
    TraitSlider(stringResource(R.string.voice_formality), R.string.voice_formality_low, R.string.voice_formality_high, traits.formality) {
        onChange(traits.copy(formality = it))
    }
    TraitSlider(stringResource(R.string.voice_warmth), R.string.voice_warmth_low, R.string.voice_warmth_high, traits.warmth) {
        onChange(traits.copy(warmth = it))
    }
    TraitSlider(stringResource(R.string.voice_directness), R.string.voice_directness_low, R.string.voice_directness_high, traits.directness) {
        onChange(traits.copy(directness = it))
    }
    TraitSlider(stringResource(R.string.voice_brevity), R.string.voice_brevity_low, R.string.voice_brevity_high, traits.brevity) {
        onChange(traits.copy(brevity = it))
    }
    InfoCard(title = stringResource(R.string.voice_example_title), body = stringResource(R.string.voice_example_caption)) {
        Text(VoiceExamples.runningLate(traits), style = MaterialTheme.typography.bodyLarge)
    }
    TextButton(onClick = { onChange(VoiceTraits.Neutral) }) { Text(stringResource(R.string.voice_reset)) }
}

@Composable
private fun TraitSlider(title: String, lowLabel: Int, highLabel: Int, value: Int, onChange: (Int) -> Unit) {
    val description = stringResource(R.string.voice_trait_value, title, value + 1)
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt().coerceIn(VoiceTraits.MIN, VoiceTraits.MAX)) },
            valueRange = VoiceTraits.MIN.toFloat()..VoiceTraits.MAX.toFloat(),
            steps = VoiceTraits.MAX - VoiceTraits.MIN - 1,
            modifier = Modifier.semantics { stateDescription = description },
        )
        Row(Modifier.fillMaxWidth()) {
            Text(stringResource(lowLabel), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(stringResource(highLabel), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun PrivacyChoiceScreen(onBack: () -> Unit, onContinue: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    var online by rememberSaveable(data != null) { mutableStateOf(data?.onlineActionsOn ?: false) }
    ScreenScaffold(title = stringResource(R.string.privacy_choice_title), onBack = onBack) {
        PrivacyTable()
        SwitchRow(
            title = stringResource(R.string.privacy_online_toggle),
            subtitle = stringResource(R.string.privacy_online_toggle_desc),
            checked = online,
            onCheckedChange = { online = it },
        )
        TextButton(onClick = { context.openUrl(BuildConfig.PRIVACY_POLICY_URL) }) { Text(stringResource(R.string.privacy_policy_link)) }
        Button(
            onClick = {
                scope.launch {
                    if (online && data?.onlineActionsOn != true) {
                        val config = graph.transforms.refreshConfig()
                        graph.privateData.grantConsent(config?.processing?.policyVersion ?: "2026-10-20", System.currentTimeMillis())
                    } else if (!online) {
                        graph.privateData.revokeConsent()
                    }
                    onContinue()
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_continue)) }
    }
}

/** Plain-language summary of what stays local and what can be sent. */
@Composable
fun PrivacyTable() {
    val rows = listOf(
        R.string.privacy_row_local_title to R.string.privacy_row_local_body,
        R.string.privacy_row_online_title to R.string.privacy_row_online_body,
        R.string.privacy_row_mic_title to R.string.privacy_row_mic_body,
        R.string.privacy_row_contacts_title to R.string.privacy_row_contacts_body,
        R.string.privacy_row_ads_title to R.string.privacy_row_ads_body,
    )
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp)) {
            rows.forEachIndexed { index, (title, body) ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                    BodyText(stringResource(body), muted = true)
                }
            }
        }
    }
}

@Composable
fun EnableKeyboardScreen(onBack: () -> Unit, onContinue: () -> Unit) {
    val context = LocalContext.current
    val status = rememberKeyboardStatus()
    ScreenScaffold(title = stringResource(R.string.enable_title), onBack = onBack) {
        ai.intentkey.ui.KeyboardSwitchCard()
        BodyText(stringResource(R.string.enable_note), muted = true)
        if (status.selected) {
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.enable_continue)) }
        } else {
            androidx.compose.material3.TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.switch_not_now)) }
        }
    }
}

@Composable
fun KeyboardTestScreen(onBack: () -> Unit, onFinish: () -> Unit) {
    val status = rememberKeyboardStatus()
    val sample = stringResource(R.string.test_sample)
    var text by rememberSaveable { mutableStateOf(sample) }
    ScreenScaffold(title = stringResource(R.string.test_title), onBack = onBack) {
        BodyText(stringResource(R.string.test_body))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.test_field_label)) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(platformImeOptions = PlatformImeOptions(PracticeTransformer.PRIVATE_IME_OPTION)),
        )
        BodyText(stringResource(if (status.selected) R.string.test_tip else R.string.test_not_active), muted = true)
        Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.test_finish)) }
    }
}
