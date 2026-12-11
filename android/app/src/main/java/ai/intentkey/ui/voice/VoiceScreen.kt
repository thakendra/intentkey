package ai.intentkey.ui.voice

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.VoiceTraits
import ai.intentkey.core.register.CulturalRegisters
import ai.intentkey.core.voice.VoiceCalibration
import ai.intentkey.core.voice.VoiceProfile
import ai.intentkey.data.LockPreferences
import ai.intentkey.data.TonePreset
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.NavRow
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.components.SwitchRow
import ai.intentkey.ui.onboarding.VoiceEditor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun VoiceScreen(
    bottomBar: @Composable () -> Unit,
    onOpenDictionary: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenGlossary: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val current = data ?: return
    var editingTone by remember { mutableStateOf<TonePreset?>(null) }

    fun setLock(lock: LockPreferences) = scope.launch { graph.privateData.setLock(lock) }

    ScreenScaffold(title = stringResource(R.string.voice_title), onBack = onBack, bottomBar = bottomBar, snackbar = snackbar) {
        SectionHeader(stringResource(R.string.voice_section))
        BodyText(stringResource(R.string.voice_intro_body), muted = true)
        SwitchRow(
            title = stringResource(R.string.voice_apply),
            checked = current.voiceEnabled,
            onCheckedChange = { on -> scope.launch { graph.privateData.setVoiceEnabled(on) } },
        )
        BodyText(stringResource(R.string.profiles_body), muted = true)
        current.profiles.forEach { profile ->
            val active = profile.id == current.activeProfile?.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .selectable(selected = active, role = Role.RadioButton) { scope.launch { graph.privateData.setActiveProfile(profile.id) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = active, onClick = null)
                Spacer(Modifier.width(8.dp))
                Text(profile.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                if (profile.samples.isNotEmpty()) {
                    Text(stringResource(R.string.profiles_samples, profile.samples.size), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { onOpenProfile(profile.id) }) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.profiles_edit, profile.name))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileTemplates.all.forEach { (nameRes, traits) ->
                val name = stringResource(nameRes)
                OutlinedButton(onClick = {
                    scope.launch {
                        val id = UUID.randomUUID().toString()
                        graph.privateData.saveProfile(VoiceProfile(id, name, traits), makeActive = current.profiles.isEmpty())
                        onOpenProfile(id)
                    }
                }) { Text(stringResource(R.string.profiles_add, name)) }
            }
        }

        SectionHeader(stringResource(R.string.tones_title))
        BodyText(stringResource(R.string.tones_body), muted = true)
        current.allTonePresets.forEach { preset ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    preset.name + if (preset.fromOrg) " · " + stringResource(R.string.tones_from_org) else "",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (!preset.fromOrg) {
                    IconButton(onClick = { editingTone = preset }) { Icon(Icons.Filled.Edit, stringResource(R.string.tones_edit, preset.name)) }
                    IconButton(onClick = { scope.launch { graph.privateData.deleteTonePreset(preset.id) } }) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.tones_delete, preset.name))
                    }
                }
            }
        }
        OutlinedButton(onClick = { editingTone = TonePreset(UUID.randomUUID().toString(), "", VoiceTraits.Neutral) }) {
            Text(stringResource(R.string.tones_new))
        }

        SectionHeader(stringResource(R.string.meaning_lock_section))
        BodyText(stringResource(R.string.meaning_lock_body), muted = true)
        val lock = current.lock
        SwitchRow(stringResource(R.string.lock_names), lock.names, { setLock(lock.copy(names = it)) })
        SwitchRow(stringResource(R.string.lock_numbers), lock.numbers, { setLock(lock.copy(numbers = it)) })
        SwitchRow(stringResource(R.string.lock_dates), lock.dates, { setLock(lock.copy(dates = it)) })
        SwitchRow(stringResource(R.string.lock_links), lock.links, { setLock(lock.copy(links = it)) })
        SwitchRow(stringResource(R.string.lock_negation), lock.negation, { setLock(lock.copy(negation = it)) })
        BodyText(stringResource(R.string.anchors_app_note), muted = true)

        SectionHeader(stringResource(R.string.lock_phrases))
        BodyText(stringResource(R.string.lock_phrases_body), muted = true)
        lock.phrases.forEach { phrase ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(phrase, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { setLock(lock.copy(phrases = lock.phrases - phrase)) }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.lock_phrase_remove, phrase))
                }
            }
        }
        var newPhrase by rememberSaveable { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newPhrase,
                onValueChange = { newPhrase = it.take(80) },
                label = { Text(stringResource(R.string.lock_phrase_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val phrase = newPhrase.trim()
                    if (phrase.isNotEmpty() && phrase !in lock.phrases) setLock(lock.copy(phrases = lock.phrases + phrase))
                    newPhrase = ""
                },
                enabled = newPhrase.isNotBlank(),
            ) { Text(stringResource(R.string.lock_phrase_add)) }
        }
        NavRow(stringResource(R.string.glossary_title), onOpenGlossary, stringResource(R.string.glossary_body), Icons.Filled.MenuBook)
        NavRow(stringResource(R.string.dictionary_title), onOpenDictionary, stringResource(R.string.dictionary_body), Icons.Filled.Spellcheck)
    }

    editingTone?.let { tone ->
        ToneDialog(
            tone = tone,
            onDismiss = { editingTone = null },
            onSave = { saved ->
                scope.launch { graph.privateData.saveTonePreset(saved) }
                editingTone = null
            },
        )
    }
}

private object ProfileTemplates {
    val all = listOf(
        R.string.profile_work to VoiceTraits(formality = 3, warmth = 2, directness = 3, brevity = 3),
        R.string.profile_friends to VoiceTraits(formality = 0, warmth = 4, directness = 2, brevity = 3),
        R.string.profile_support to VoiceTraits(formality = 3, warmth = 3, directness = 2, brevity = 2),
        R.string.profile_custom to VoiceTraits.Neutral,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneDialog(tone: TonePreset, onDismiss: () -> Unit, onSave: (TonePreset) -> Unit) {
    var name by rememberSaveable { mutableStateOf(tone.name) }
    var traits by remember { mutableStateOf(tone.traits) }
    var register by rememberSaveable { mutableStateOf(tone.register) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tones_edit_title)) },
        text = {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.tones_name)) }, singleLine = true)
                VoiceEditor(traits) { traits = it }
                Text(stringResource(R.string.register_title), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(register == null, { register = null }, label = { Text(stringResource(R.string.register_none)) })
                    CulturalRegisters.all.filter { it.language in setOf("en", "es", "fr", "de") }.forEach { r ->
                        FilterChip(register == r.id, { register = r.id }, label = { Text("${r.label} (${r.language})") })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(tone.copy(name = name.trim(), traits = traits, register = register)) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Edits one profile: name, traits, and optional calibration samples that never leave the phone. */
@Composable
fun ProfileEditorScreen(profileId: String, onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val profile = data?.profiles?.firstOrNull { it.id == profileId } ?: return
    var name by rememberSaveable(profile.id) { mutableStateOf(profile.name) }
    var traits by remember(profile.id) { mutableStateOf(profile.traits) }
    var samples by remember(profile.id) { mutableStateOf(profile.samples) }
    var newSample by rememberSaveable { mutableStateOf("") }
    var confirmSensitive by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val calibrated = stringResource(R.string.samples_calibrated)
    val tooShort = stringResource(R.string.samples_too_short)

    fun save() = scope.launch { graph.privateData.saveProfile(profile.copy(name = name.trim().ifEmpty { profile.name }, traits = traits, samples = samples)) }

    ScreenScaffold(title = profile.name, onBack = { save(); onBack() }, snackbar = snackbar) {
        OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.profiles_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        VoiceEditor(traits) { traits = it }

        SectionHeader(stringResource(R.string.samples_title))
        BodyText(stringResource(R.string.samples_body), muted = true)
        samples.forEachIndexed { index, sample ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(sample, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 3)
                IconButton(onClick = { samples = samples.filterIndexed { i, _ -> i != index } }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.samples_delete))
                }
            }
        }
        OutlinedTextField(
            value = newSample,
            onValueChange = { newSample = it.take(400) },
            label = { Text(stringResource(R.string.samples_hint)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (VoiceCalibration.looksSensitive(newSample)) confirmSensitive = true
                    else { samples = samples + newSample.trim(); newSample = "" }
                },
                enabled = newSample.isNotBlank() && samples.size < 10,
            ) { Text(stringResource(R.string.samples_add)) }
            Button(
                onClick = {
                    val derived = VoiceCalibration.fromSamples(samples)
                    scope.launch { snackbar.showSnackbar(if (derived != null) calibrated else tooShort) }
                    if (derived != null) traits = derived
                },
                enabled = samples.isNotEmpty(),
            ) { Text(stringResource(R.string.samples_calibrate)) }
        }
        if (samples.isNotEmpty()) TextButton(onClick = { samples = emptyList() }) { Text(stringResource(R.string.samples_delete_all)) }

        Button(onClick = { save(); onBack() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_save)) }
        OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.profiles_delete)) }
    }

    if (confirmSensitive) {
        AlertDialog(
            onDismissRequest = { confirmSensitive = false },
            title = { Text(stringResource(R.string.samples_sensitive_title)) },
            text = { Text(stringResource(R.string.samples_sensitive_body)) },
            confirmButton = {
                TextButton(onClick = { samples = samples + newSample.trim(); newSample = ""; confirmSensitive = false }) {
                    Text(stringResource(R.string.samples_save_anyway))
                }
            },
            dismissButton = { TextButton(onClick = { confirmSensitive = false }) { Text(stringResource(R.string.samples_edit_first)) } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.profiles_delete)) },
            text = { Text(stringResource(R.string.profiles_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        graph.privateData.deleteProfile(profile.id)
                        onBack()
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
