package ai.intentkey.ui.settings

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.data.HapticsMode
import ai.intentkey.data.KeyHeight
import ai.intentkey.data.OneHandedMode
import ai.intentkey.data.Plan
import ai.intentkey.data.ThemeMode
import ai.intentkey.ime.ui.labelRes
import ai.intentkey.ui.KeyboardSetup
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ChoiceRow
import ai.intentkey.ui.components.NavRow
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.components.SwitchRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ShortText
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    bottomBar: @Composable () -> Unit,
    onOpenSubscription: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenDictionary: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenPhrases: () -> Unit,
    onOpenStyles: () -> Unit,
    onOpenGlossary: () -> Unit,
    onOpenOrganization: () -> Unit,
    onOpenThemes: () -> Unit,
    onOpenImages: () -> Unit,
    onOpenStudy: () -> Unit,
    onOpenLanguages: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenUsage: () -> Unit = {},
    onOpenFeedback: () -> Unit = {},
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val state by graph.settings.state.collectAsStateWithLifecycle()
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val settings = state ?: return
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val resetDone = stringResource(R.string.settings_reset_done)
    fun update(block: (ai.intentkey.data.KeyboardSettings) -> ai.intentkey.data.KeyboardSettings) = graph.settings.launchUpdate(block)

    ScreenScaffold(title = stringResource(R.string.nav_settings), bottomBar = bottomBar, snackbar = snackbar) {
        // Keyboard languages, Personal Voice and privacy were tabs before Home, Calendar and Assistant.
        NavRow(stringResource(R.string.nav_languages), onOpenLanguages, stringResource(R.string.settings_languages_desc), Icons.Filled.Language)
        NavRow(stringResource(R.string.voice_title), onOpenVoice, stringResource(R.string.settings_voice_desc), Icons.Filled.RecordVoiceOver)
        NavRow(stringResource(R.string.nav_privacy), onOpenPrivacy, stringResource(R.string.settings_privacy_desc), Icons.Filled.Shield)
        NavRow(stringResource(R.string.tool_notes), onOpenNotes, stringResource(R.string.settings_notes_desc), Icons.Filled.StickyNote2)
        SectionHeader(stringResource(R.string.settings_section_typing))
        SwitchRow(stringResource(R.string.settings_autocorrect), settings.autocorrect, { v -> update { it.copy(autocorrect = v) } }, stringResource(R.string.settings_autocorrect_desc))
        SwitchRow(stringResource(R.string.settings_suggestions), settings.suggestions, { v -> update { it.copy(suggestions = v) } })
        SwitchRow(stringResource(R.string.settings_auto_caps), settings.autoCapitalize, { v -> update { it.copy(autoCapitalize = v) } })
        SwitchRow(stringResource(R.string.settings_double_space), settings.doubleSpacePeriod, { v -> update { it.copy(doubleSpacePeriod = v) } })
        SwitchRow(stringResource(R.string.settings_number_row), settings.numberRow, { v -> update { it.copy(numberRow = v) } })
        SwitchRow(stringResource(R.string.settings_multilingual), settings.multilingualSuggestions, { v -> update { it.copy(multilingualSuggestions = v) } }, stringResource(R.string.settings_multilingual_desc))
        SwitchRow(stringResource(R.string.settings_french_spacing), settings.frenchSpacing, { v -> update { it.copy(frenchSpacing = v) } }, stringResource(R.string.settings_french_spacing_desc))
        SwitchRow(stringResource(R.string.settings_edit_bar), settings.editBar, { v -> update { it.copy(editBar = v) } }, stringResource(R.string.settings_edit_bar_desc))
        SwitchRow(stringResource(R.string.settings_situation), settings.situationChips, { v -> update { it.copy(situationChips = v) } }, stringResource(R.string.settings_situation_desc))
        NavRow(stringResource(R.string.settings_dictionary), onOpenDictionary, icon = Icons.Filled.Spellcheck)
        NavRow(stringResource(R.string.tools_phrases), onOpenPhrases, stringResource(R.string.settings_phrases_desc), Icons.Filled.ShortText)

        SwitchRow(stringResource(R.string.settings_clipboard), settings.clipboardHistory, { v -> update { it.copy(clipboardHistory = v) } }, stringResource(R.string.settings_clipboard_desc))
        if (settings.enabledLanguages.any { ai.intentkey.core.action.ComposeHints.nativeScript(it) != null && it != "mr" }) {
            SwitchRow(stringResource(R.string.settings_nepali_devanagari), settings.nativeScript, { v -> update { it.copy(nativeScript = v) } }, stringResource(R.string.settings_nepali_devanagari_desc))
        }

        SectionHeader(stringResource(R.string.settings_section_translation))
        NavRow(stringResource(R.string.studio_images_title), onOpenImages, stringResource(R.string.studio_images_nav_desc), Icons.Filled.Image)
        NavRow(stringResource(R.string.study_title), onOpenStudy, stringResource(R.string.study_nav_desc), Icons.Filled.School)
        SwitchRow(stringResource(R.string.settings_preview_languages), settings.previewLanguages, { v -> update { it.copy(previewLanguages = v) } }, stringResource(R.string.settings_preview_languages_desc))
        SwitchRow(stringResource(R.string.settings_preserve_loanwords), settings.preserveLoanwords, { v -> update { it.copy(preserveLoanwords = v) } }, stringResource(R.string.settings_preserve_loanwords_desc))
        SwitchRow(stringResource(R.string.settings_preserve_scripts), settings.preserveScripts, { v -> update { it.copy(preserveScripts = v) } }, stringResource(R.string.settings_preserve_scripts_desc))
        NavRow(stringResource(R.string.glossary_title), onOpenGlossary, stringResource(R.string.glossary_body), Icons.Filled.MenuBook)
        NavRow(stringResource(R.string.styles_title), onOpenStyles, stringResource(R.string.styles_nav_desc), Icons.Filled.Tune)

        SectionHeader(stringResource(R.string.settings_section_look))
        val installedThemes by graph.themes.installed.collectAsStateWithLifecycle()
        val themeName = installedThemes[settings.themeId]?.name ?: stringResource(R.string.studio_default_name)
        NavRow(stringResource(R.string.studio_title), onOpenThemes, stringResource(R.string.studio_current, themeName), Icons.Filled.Palette)
        ChoiceRow(
            stringResource(R.string.settings_theme),
            listOf(ThemeMode.SYSTEM to stringResource(R.string.theme_system), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark)),
            settings.theme,
        ) { v -> update { it.copy(theme = v) } }
        if (settings.themeId != ai.intentkey.data.DEFAULT_THEME_ID) BodyText(stringResource(R.string.studio_theme_mode_note), muted = true)
        ChoiceRow(
            stringResource(R.string.settings_key_height),
            listOf(KeyHeight.COMPACT to stringResource(R.string.key_height_compact), KeyHeight.DEFAULT to stringResource(R.string.key_height_default), KeyHeight.LARGE to stringResource(R.string.key_height_large)),
            settings.keyHeight,
        ) { v -> update { it.copy(keyHeight = v) } }
        ChoiceRow(
            stringResource(R.string.settings_haptics),
            listOf(HapticsMode.SYSTEM to stringResource(R.string.haptics_system), HapticsMode.ON to stringResource(R.string.haptics_on), HapticsMode.OFF to stringResource(R.string.haptics_off)),
            settings.haptics,
        ) { v -> update { it.copy(haptics = v) } }
        SwitchRow(stringResource(R.string.settings_sound), settings.sound, { v -> update { it.copy(sound = v) } })
        SwitchRow(stringResource(R.string.settings_high_contrast), settings.highContrast, { v -> update { it.copy(highContrast = v) } })

        SectionHeader(stringResource(R.string.settings_section_accessibility))
        SwitchRow(stringResource(R.string.settings_large_toolbar), settings.largeToolbar, { v -> update { it.copy(largeToolbar = v) } }, stringResource(R.string.settings_large_toolbar_desc))
        ChoiceRow(
            stringResource(R.string.settings_one_handed),
            listOf(OneHandedMode.OFF to stringResource(R.string.one_handed_off), OneHandedMode.LEFT to stringResource(R.string.one_handed_left), OneHandedMode.RIGHT to stringResource(R.string.one_handed_right)),
            settings.oneHanded,
        ) { v -> update { it.copy(oneHanded = v) } }

        SectionHeader(stringResource(R.string.settings_section_toolbar))
        BodyText(stringResource(R.string.settings_toolbar_body), muted = true)
        val order = settings.toolbarOrder
        order.forEachIndexed { index, action ->
            if (index == ai.intentkey.core.action.IntentAction.VISIBLE_IN_TOOLBAR) HorizontalDivider()
            val name = stringResource(action.labelRes())
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 16.dp))
                IconButton(onClick = { update { it.copy(toolbarOrder = order.toMutableList().apply { add(index - 1, removeAt(index)) }) } }, enabled = index > 0) {
                    Icon(Icons.Filled.ArrowUpward, stringResource(R.string.settings_move_up, name))
                }
                IconButton(onClick = { update { it.copy(toolbarOrder = order.toMutableList().apply { add(index + 1, removeAt(index)) }) } }, enabled = index < order.lastIndex) {
                    Icon(Icons.Filled.ArrowDownward, stringResource(R.string.settings_move_down, name))
                }
            }
        }

        SectionHeader(stringResource(R.string.settings_section_plan))
        NavRow(
            stringResource(if (data?.plan == Plan.PLUS) R.string.settings_plan_plus else R.string.settings_plan_free),
            onOpenSubscription,
            icon = Icons.Filled.Star,
        )
        NavRow(stringResource(R.string.usage_title), onOpenUsage, stringResource(R.string.usage_nav_desc), Icons.Filled.Insights)

        SectionHeader(stringResource(R.string.org_title))
        NavRow(data?.org?.name ?: stringResource(R.string.org_title), onOpenOrganization, stringResource(R.string.org_nav_desc), Icons.Filled.Groups)

        SectionHeader(stringResource(R.string.settings_section_more))
        NavRow(stringResource(R.string.settings_system_keyboards), { KeyboardSetup.openKeyboardSettings(context) }, icon = Icons.Filled.Keyboard)
        NavRow(stringResource(R.string.settings_help), onOpenHelp, icon = Icons.Filled.Help)
        NavRow(stringResource(R.string.feedback_title), onOpenFeedback, stringResource(R.string.feedback_nav_desc), Icons.Filled.Feedback)
        NavRow(stringResource(R.string.settings_licenses), onOpenLicenses, icon = Icons.Filled.Gavel)
        NavRow(stringResource(R.string.settings_reset), {
            scope.launch {
                graph.settings.resetKeyboardPreferences()
                snackbar.showSnackbar(resetDone)
            }
        }, icon = Icons.Filled.RestartAlt)
        BodyText(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), muted = true)
    }
}

@Composable
fun DictionaryScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val words = data?.protectedWords.orEmpty().sortedBy { it.lowercase() }
    ScreenScaffold(title = stringResource(R.string.dictionary_title), onBack = onBack) {
        BodyText(stringResource(R.string.dictionary_body), muted = true)
        if (words.isEmpty()) BodyText(stringResource(R.string.dictionary_empty))
        words.forEach { word ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(word, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { scope.launch { graph.privateData.unprotectWord(word) } }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.dictionary_remove, word))
                }
            }
        }
    }
}
