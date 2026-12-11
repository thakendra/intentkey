package ai.intentkey.data

import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.lang.LanguageCatalog
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Keyboard preferences. This store is the only one included in Android backup. */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class KeyHeight(val rowDp: Int) { COMPACT(50), DEFAULT(56), LARGE(64) }

enum class HapticsMode { SYSTEM, ON, OFF }

enum class OneHandedMode { OFF, LEFT, RIGHT }

data class TranslationPrefs(
    /** "auto" or a language code. */
    val source: String = "auto",
    val target: String = "es",
    val formality: ai.intentkey.core.action.Formality = ai.intentkey.core.action.Formality.DEFAULT,
)

data class KeyboardSettings(
    val onboardingComplete: Boolean = false,
    val enabledLanguages: List<String> = listOf("en"),
    val activeLanguage: String = "en",
    val translation: TranslationPrefs = TranslationPrefs(),
    val theme: ThemeMode = ThemeMode.DARK,
    val keyHeight: KeyHeight = KeyHeight.DEFAULT,
    val sound: Boolean = false,
    val haptics: HapticsMode = HapticsMode.SYSTEM,
    val numberRow: Boolean = false,
    val autocorrect: Boolean = true,
    val suggestions: Boolean = true,
    val autoCapitalize: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val highContrast: Boolean = false,
    val toolbarOrder: List<IntentAction> = IntentAction.defaultOrder,
    val oneHanded: OneHandedMode = OneHandedMode.OFF,
    /** Bigger, two-row toolbar for switch access, voice control and motor accessibility. */
    val largeToolbar: Boolean = false,
    /** Undo, Redo, History and AI Edit above the suggestions. */
    val editBar: Boolean = true,
    /** Narrow no-break space before ? ! ; : when typing French. */
    val frenchSpacing: Boolean = true,
    /** Merge suggestions from every enabled language that has a dictionary. */
    val multilingualSuggestions: Boolean = true,
    /** Show translation pairs that have not passed evaluation yet, labelled as previews. */
    val previewLanguages: Boolean = false,
    /** Put the actions that fit the current draft first. */
    val situationChips: Boolean = true,
    /** Simplify slider default, 1 (very simple) to 5 (advanced). */
    val simplifyLevel: Int = 2,
    /** Keep non-Latin scripts as written in translations. */
    val preserveScripts: Boolean = true,
    /** Lock capitalized words and segments already in the target language when translating. */
    val preserveLoanwords: Boolean = true,
    /** Applied keyboard theme: [DEFAULT_THEME_ID] or an installed theme's id. */
    val themeId: String = DEFAULT_THEME_ID,
    /**
     * Nepali, Hindi, Bengali and Urdu: type romanized, get the language's own script
     * ("kasto cha" → "कस्तो छ", "kemon acho" → "কেমন আছো"). Off keeps romanized typing.
     */
    val nativeScript: Boolean = true,
    /** Clipboard memory: recent copies for an hour (in memory only) and pinned items. */
    val clipboardHistory: Boolean = true,
    /** Theme Studio favorites (theme ids). */
    val favoriteThemes: Set<String> = emptySet(),
)

/** The built-in theme that follows the Light/Dark setting; it can't be uninstalled. */
const val DEFAULT_THEME_ID = "default"

class SettingsRepository(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
) {
    /** Initialized immediately with defaults so screens render on frame 1 without delay or splash hang. */
    val state: StateFlow<KeyboardSettings> = store.data
        .catch { emit(emptyPreferences()) }
        .map(::read)
        .stateIn(scope, SharingStarted.Eagerly, KeyboardSettings())

    val current: KeyboardSettings get() = state.value

    suspend fun update(transform: (KeyboardSettings) -> KeyboardSettings) {
        store.edit { prefs -> write(prefs, transform(read(prefs))) }
    }

    fun launchUpdate(transform: (KeyboardSettings) -> KeyboardSettings) {
        scope.launch { update(transform) }
    }

    /** Restores keyboard preferences to defaults while keeping onboarding progress and languages. */
    suspend fun resetKeyboardPreferences() = update {
        KeyboardSettings(
            onboardingComplete = it.onboardingComplete,
            enabledLanguages = it.enabledLanguages,
            activeLanguage = it.activeLanguage,
            translation = it.translation,
            favoriteThemes = it.favoriteThemes,
        )
    }

    private fun read(prefs: Preferences): KeyboardSettings {
        val defaults = KeyboardSettings()
        val languages = prefs[LANGUAGES]?.split(',')
            ?.filter { LanguageCatalog.byCode(it) != null }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: defaults.enabledLanguages
        val active = prefs[ACTIVE_LANGUAGE]?.takeIf { it in languages } ?: languages.first()
        return KeyboardSettings(
            onboardingComplete = prefs[ONBOARDING_COMPLETE] ?: false,
            enabledLanguages = languages,
            activeLanguage = active,
            translation = TranslationPrefs(
                source = prefs[TRANSLATION_SOURCE] ?: defaults.translation.source,
                target = prefs[TRANSLATION_TARGET] ?: defaults.translation.target,
                formality = enumOr(prefs[TRANSLATION_FORMALITY], defaults.translation.formality),
            ),
            theme = enumOr(prefs[THEME], defaults.theme),
            keyHeight = enumOr(prefs[KEY_HEIGHT], defaults.keyHeight),
            sound = prefs[SOUND] ?: defaults.sound,
            haptics = enumOr(prefs[HAPTICS], defaults.haptics),
            numberRow = prefs[NUMBER_ROW] ?: defaults.numberRow,
            autocorrect = prefs[AUTOCORRECT] ?: defaults.autocorrect,
            suggestions = prefs[SUGGESTIONS] ?: defaults.suggestions,
            autoCapitalize = prefs[AUTO_CAPS] ?: defaults.autoCapitalize,
            doubleSpacePeriod = prefs[DOUBLE_SPACE] ?: defaults.doubleSpacePeriod,
            highContrast = prefs[HIGH_CONTRAST] ?: defaults.highContrast,
            toolbarOrder = IntentAction.parseOrder(prefs[TOOLBAR_ORDER]),
            oneHanded = enumOr(prefs[ONE_HANDED], defaults.oneHanded),
            largeToolbar = prefs[LARGE_TOOLBAR] ?: defaults.largeToolbar,
            editBar = prefs[EDIT_BAR] ?: defaults.editBar,
            frenchSpacing = prefs[FRENCH_SPACING] ?: defaults.frenchSpacing,
            multilingualSuggestions = prefs[MULTILINGUAL] ?: defaults.multilingualSuggestions,
            previewLanguages = prefs[PREVIEW_LANGUAGES] ?: defaults.previewLanguages,
            situationChips = prefs[SITUATION_CHIPS] ?: defaults.situationChips,
            simplifyLevel = (prefs[SIMPLIFY_LEVEL]?.toIntOrNull() ?: defaults.simplifyLevel).coerceIn(1, 5),
            preserveScripts = prefs[PRESERVE_SCRIPTS] ?: defaults.preserveScripts,
            preserveLoanwords = prefs[PRESERVE_LOANWORDS] ?: defaults.preserveLoanwords,
            themeId = prefs[THEME_ID] ?: defaults.themeId,
            nativeScript = prefs[NEPALI_DEVANAGARI] ?: defaults.nativeScript,
            clipboardHistory = prefs[CLIPBOARD_HISTORY] ?: defaults.clipboardHistory,
            favoriteThemes = prefs[FAVORITE_THEMES] ?: defaults.favoriteThemes,
        )
    }

    private fun write(prefs: androidx.datastore.preferences.core.MutablePreferences, settings: KeyboardSettings) {
        prefs[ONBOARDING_COMPLETE] = settings.onboardingComplete
        prefs[LANGUAGES] = settings.enabledLanguages.joinToString(",")
        prefs[ACTIVE_LANGUAGE] = settings.activeLanguage
        prefs[TRANSLATION_SOURCE] = settings.translation.source
        prefs[TRANSLATION_TARGET] = settings.translation.target
        prefs[TRANSLATION_FORMALITY] = settings.translation.formality.name
        prefs[THEME] = settings.theme.name
        prefs[KEY_HEIGHT] = settings.keyHeight.name
        prefs[SOUND] = settings.sound
        prefs[HAPTICS] = settings.haptics.name
        prefs[NUMBER_ROW] = settings.numberRow
        prefs[AUTOCORRECT] = settings.autocorrect
        prefs[SUGGESTIONS] = settings.suggestions
        prefs[AUTO_CAPS] = settings.autoCapitalize
        prefs[DOUBLE_SPACE] = settings.doubleSpacePeriod
        prefs[HIGH_CONTRAST] = settings.highContrast
        prefs[TOOLBAR_ORDER] = IntentAction.serializeOrder(settings.toolbarOrder)
        prefs[ONE_HANDED] = settings.oneHanded.name
        prefs[LARGE_TOOLBAR] = settings.largeToolbar
        prefs[EDIT_BAR] = settings.editBar
        prefs[FRENCH_SPACING] = settings.frenchSpacing
        prefs[MULTILINGUAL] = settings.multilingualSuggestions
        prefs[PREVIEW_LANGUAGES] = settings.previewLanguages
        prefs[SITUATION_CHIPS] = settings.situationChips
        prefs[SIMPLIFY_LEVEL] = settings.simplifyLevel.toString()
        prefs[PRESERVE_SCRIPTS] = settings.preserveScripts
        prefs[PRESERVE_LOANWORDS] = settings.preserveLoanwords
        prefs[THEME_ID] = settings.themeId
        prefs[NEPALI_DEVANAGARI] = settings.nativeScript
        prefs[CLIPBOARD_HISTORY] = settings.clipboardHistory
        prefs[FAVORITE_THEMES] = settings.favoriteThemes
    }

    private inline fun <reified T : Enum<T>> enumOr(value: String?, fallback: T): T =
        value?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: fallback

    private companion object {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val LANGUAGES = stringPreferencesKey("languages")
        val ACTIVE_LANGUAGE = stringPreferencesKey("active_language")
        val TRANSLATION_SOURCE = stringPreferencesKey("translation_source")
        val TRANSLATION_TARGET = stringPreferencesKey("translation_target")
        val TRANSLATION_FORMALITY = stringPreferencesKey("translation_formality")
        val THEME = stringPreferencesKey("theme")
        val KEY_HEIGHT = stringPreferencesKey("key_height")
        val SOUND = booleanPreferencesKey("sound")
        val HAPTICS = stringPreferencesKey("haptics")
        val NUMBER_ROW = booleanPreferencesKey("number_row")
        val AUTOCORRECT = booleanPreferencesKey("autocorrect")
        val SUGGESTIONS = booleanPreferencesKey("suggestions")
        val AUTO_CAPS = booleanPreferencesKey("auto_caps")
        val DOUBLE_SPACE = booleanPreferencesKey("double_space")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val TOOLBAR_ORDER = stringPreferencesKey("toolbar_order")
        val ONE_HANDED = stringPreferencesKey("one_handed")
        val LARGE_TOOLBAR = booleanPreferencesKey("large_toolbar")
        val EDIT_BAR = booleanPreferencesKey("edit_bar")
        val FRENCH_SPACING = booleanPreferencesKey("french_spacing")
        val MULTILINGUAL = booleanPreferencesKey("multilingual_suggestions")
        val PREVIEW_LANGUAGES = booleanPreferencesKey("preview_languages")
        val SITUATION_CHIPS = booleanPreferencesKey("situation_chips")
        val SIMPLIFY_LEVEL = stringPreferencesKey("simplify_level")
        val PRESERVE_SCRIPTS = booleanPreferencesKey("preserve_scripts")
        val PRESERVE_LOANWORDS = booleanPreferencesKey("preserve_loanwords")
        val THEME_ID = stringPreferencesKey("theme_id")
        /** Named for its first language; now covers every native-script language. */
        val NEPALI_DEVANAGARI = booleanPreferencesKey("nepali_devanagari")
        val CLIPBOARD_HISTORY = booleanPreferencesKey("clipboard_history")
        val FAVORITE_THEMES = androidx.datastore.preferences.core.stringSetPreferencesKey("favorite_themes")
    }
}
