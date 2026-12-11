package ai.intentkey.ui.languages

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.lang.Capability
import ai.intentkey.core.lang.LanguageCatalog
import ai.intentkey.core.lang.LanguageInfo
import ai.intentkey.core.lang.SupportLevel
import ai.intentkey.ime.ui.languageName
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun LanguagesScreen(bottomBar: @Composable () -> Unit, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val graph = context.appGraph
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val enabled = settings?.enabledLanguages ?: listOf("en")
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lastOne = stringResource(R.string.languages_last_one)

    fun save(languages: List<String>) = graph.settings.launchUpdate {
        it.copy(enabledLanguages = languages, activeLanguage = if (it.activeLanguage in languages) it.activeLanguage else languages.first())
    }

    ScreenScaffold(title = stringResource(R.string.nav_languages), onBack = onBack, bottomBar = bottomBar, snackbar = snackbar) {
        SectionHeader(stringResource(R.string.languages_enabled))
        enabled.forEachIndexed { index, code ->
            val language = LanguageCatalog.byCode(code) ?: return@forEachIndexed
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(language.nativeName, style = MaterialTheme.typography.bodyLarge)
                    Text(language.englishName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { save(enabled.toMutableList().apply { add(index - 1, removeAt(index)) }) }, enabled = index > 0) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.languages_move_up, language.englishName))
                }
                IconButton(onClick = { save(enabled.toMutableList().apply { add(index + 1, removeAt(index)) }) }, enabled = index < enabled.lastIndex) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.languages_move_down, language.englishName))
                }
                IconButton(onClick = {
                    if (enabled.size == 1) scope.launch { snackbar.showSnackbar(lastOne) } else save(enabled - code)
                }) {
                    Icon(Icons.Filled.RemoveCircleOutline, contentDescription = stringResource(R.string.languages_remove, language.englishName))
                }
            }
        }
        val available = LanguageCatalog.all.filter { it.code !in enabled }
        if (available.isNotEmpty()) {
            SectionHeader(stringResource(R.string.languages_available))
            available.forEach { language ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(language.nativeName, style = MaterialTheme.typography.bodyLarge)
                        Text(language.englishName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { save(enabled + language.code) }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.languages_add, language.englishName))
                    }
                }
            }
        }
        BodyText(stringResource(R.string.languages_included), muted = true)
        PacksSection(snackbar)

        SectionHeader(stringResource(R.string.languages_translation_title))
        val translation = settings?.translation
        BodyText(
            LanguageCatalog.translationPairs.sortedBy { it.first }.joinToString("\n") { (from, to) -> "${languageName(from)} → ${languageName(to)}" } +
                (translation?.let { "\n\n" + stringResource(R.string.translate_to) + ": " + languageName(it.target) } ?: ""),
        )

        SectionHeader(stringResource(R.string.languages_matrix_title))
        SupportMatrix(LanguageCatalog.all)
        BodyText(stringResource(R.string.languages_beta_note), muted = true)
        SectionHeader(stringResource(R.string.languages_limitations))
        LanguageCatalog.all.forEach { language ->
            if (language.limitations.isNotEmpty()) {
                Text(language.englishName, style = MaterialTheme.typography.titleMedium)
                language.limitations.forEach { BodyText("• $it", muted = true) }
            }
        }
    }
}

private val matrixCapabilities = listOf(
    Capability.LAYOUT to R.string.capability_layout,
    Capability.SUGGESTIONS to R.string.capability_suggestions,
    Capability.AUTOCORRECT to R.string.capability_autocorrect,
    Capability.REWRITE to R.string.capability_rewrite,
    Capability.TRANSLATION to R.string.capability_translation,
    Capability.DICTATION to R.string.capability_dictation,
    Capability.ON_DEVICE to R.string.capability_on_device,
)

/** The published support matrix: capability levels stated separately per language. */
@Composable
fun SupportMatrix(languages: List<LanguageInfo>) {
    val levels = mapOf(
        SupportLevel.SUPPORTED to stringResource(R.string.level_supported),
        SupportLevel.BETA to stringResource(R.string.level_beta),
        SupportLevel.NOT_AVAILABLE to stringResource(R.string.level_none),
    )
    val capabilityLabels = matrixCapabilities.map { (capability, label) -> capability to stringResource(label) }
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row(Modifier.padding(vertical = 6.dp)) {
            Text("", Modifier.width(96.dp))
            capabilityLabels.forEach { (_, label) ->
                Text(label, Modifier.width(92.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
        }
        HorizontalDivider()
        languages.forEach { language ->
            val rowDescription = capabilityLabels.joinToString(", ") { (capability, label) -> "$label: ${levels[language.level(capability)]}" }
            // Screen readers get one sentence per language instead of a grid of cells.
            Row(Modifier.padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = "${language.englishName}. $rowDescription" }) {
                Text(language.englishName, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                capabilityLabels.forEach { (capability, _) ->
                    val level = language.level(capability)
                    Text(
                        levels.getValue(level),
                        Modifier.width(92.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = when (level) {
                            SupportLevel.SUPPORTED -> MaterialTheme.colorScheme.tertiary
                            SupportLevel.BETA -> MaterialTheme.colorScheme.primary
                            SupportLevel.NOT_AVAILABLE -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            HorizontalDivider()
        }
    }
}

/**
 * Language packs: checked only when the user asks, with the download size shown before anything is
 * fetched, and the checksum verified before the pack is used.
 */
@Composable
private fun PacksSection(snackbar: SnackbarHostState) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf<List<ai.intentkey.core.action.LanguagePack>?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<ai.intentkey.core.action.LanguagePack?>(null) }
    val unreachable = stringResource(R.string.packs_unreachable)
    val corrupt = stringResource(R.string.packs_corrupt)
    val installed = stringResource(R.string.packs_installed)
    SectionHeader(stringResource(R.string.packs_title))
    BodyText(stringResource(R.string.packs_body), muted = true)
    data?.packs.orEmpty().forEach { pack ->
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.packs_row, languageName(pack.language), pack.version, formatSize(pack.bytes)),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = { scope.launch { graph.packs.remove(pack.language) } }) {
                Text(stringResource(R.string.action_delete))
            }
        }
    }
    available?.filter { pack -> data?.packs.orEmpty().none { it.language == pack.language && it.version >= pack.version } }?.forEach { pack ->
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.packs_row, languageName(pack.language), pack.version, formatSize(pack.bytes)),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = { confirm = pack }) { Text(stringResource(R.string.packs_download)) }
        }
    }
    if (available?.isEmpty() == true) BodyText(stringResource(R.string.packs_none), muted = true)
    androidx.compose.material3.OutlinedButton(
        onClick = {
            checking = true
            scope.launch {
                available = graph.packs.available()
                if (available == null) snackbar.showSnackbar(unreachable)
                checking = false
            }
        },
        enabled = !checking,
    ) { Text(stringResource(R.string.packs_check)) }

    confirm?.let { pack ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.packs_confirm_title, languageName(pack.language))) },
            text = { Text(stringResource(R.string.packs_confirm_body, formatSize(pack.bytes), pack.license)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        val result = graph.packs.install(pack)
                        snackbar.showSnackbar(
                            when (result) {
                                ai.intentkey.data.PackRepository.Result.Ok -> installed
                                ai.intentkey.data.PackRepository.Result.Corrupt -> corrupt
                                ai.intentkey.data.PackRepository.Result.Unreachable -> unreachable
                            },
                        )
                    }
                }) { Text(stringResource(R.string.packs_download)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private fun formatSize(bytes: Long): String = if (bytes >= 1_000_000) "%.1f MB".format(bytes / 1_000_000.0) else "${bytes / 1000} KB"