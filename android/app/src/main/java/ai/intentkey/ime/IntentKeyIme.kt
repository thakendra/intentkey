package ai.intentkey.ime

import ai.intentkey.AppGraph
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.GlossaryItem
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.OnlineActionsPolicy
import ai.intentkey.core.action.TransformRequest
import ai.intentkey.core.lang.Capability
import ai.intentkey.core.lang.LanguageCatalog
import ai.intentkey.core.layout.KeyCode
import ai.intentkey.core.layout.KeyDef
import ai.intentkey.core.layout.KeyboardLayouts
import ai.intentkey.core.layout.KeyboardPage
import ai.intentkey.core.layout.LayoutOptions
import ai.intentkey.core.layout.PageKind
import ai.intentkey.core.lang.RomanTransliterator
import ai.intentkey.core.local.LocalFixer
import ai.intentkey.core.local.LocalModels
import ai.intentkey.core.local.SpeechCleanup
import ai.intentkey.core.lock.LockSettings
import ai.intentkey.core.policy.FieldCapabilities
import ai.intentkey.core.policy.FieldPolicy
import ai.intentkey.core.policy.KeyboardMode
import ai.intentkey.core.predict.SuggestionResult
import ai.intentkey.core.register.CulturalRegister
import ai.intentkey.core.register.CulturalRegisters
import ai.intentkey.core.shortcuts.Phrase
import ai.intentkey.core.shortcuts.PhraseExpander
import ai.intentkey.core.situation.DraftSignals
import ai.intentkey.core.situation.SituationAdvisor
import ai.intentkey.core.snapshot.IntentSnapshot
import ai.intentkey.core.voice.VoiceProfile
import ai.intentkey.data.AppStyleRule
import ai.intentkey.data.HapticsMode
import ai.intentkey.data.KeyboardSettings
import ai.intentkey.data.OneHandedMode
import ai.intentkey.data.ParkedDraft
import ai.intentkey.data.DEFAULT_THEME_ID
import ai.intentkey.data.ThemeMode
import ai.intentkey.data.TonePreset
import ai.intentkey.data.TranslationPrefs
import ai.intentkey.ime.ui.ChromeState
import ai.intentkey.ime.ui.ImePanel
import ai.intentkey.ime.ui.ImeTheme
import ai.intentkey.ime.ui.ImeTopBar
import ai.intentkey.ime.ui.ImeUiCallbacks
import ai.intentkey.ime.ui.StripState
import ai.intentkey.ime.ui.SuggestionSlot
import ai.intentkey.ime.ui.labelRes
import ai.intentkey.net.ActionError
import ai.intentkey.net.TransformOutcome
import ai.intentkey.net.Transformer
import ai.intentkey.ui.MainActivity
import ai.intentkey.ui.PermissionActivity
import ai.intentkey.ui.editor.EditorActivity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.text.LineBreaker
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID

/**
 * The IntentKey keyboard. Typing works fully offline; online actions run only when the user taps
 * one, has opted in, and the field, organization and device policy allow it.
 */
class IntentKeyIme :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner,
    InputController.Listener,
    KeyboardView.Listener,
    ImeUiCallbacks {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    private lateinit var graph: AppGraph
    private val scope = MainScope()
    private lateinit var input: InputController
    private lateinit var actions: ActionController
    private lateinit var dictation: DictationController
    private val chrome = MutableStateFlow(ChromeState())

    private var keyboardView: KeyboardView? = null
    private var panelView: ComposeView? = null
    private var emojiContainer: View? = null
    private var rootView: View? = null

    private var editorInfo: EditorInfo? = null
    /** Undo/redo steps and versions for the focused field; memory only, cleared when the field changes. */
    private val editHistory = ai.intentkey.core.history.EditHistory()
    private var recorder: RecordingEditor? = null
    private var historyField: String? = null

    // ---- Smart Reply clipboard chip ------------------------------------------------------------
    private val clipboard: ClipboardManager? by lazy { getSystemService(ClipboardManager::class.java) }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { updateReplyClip() }
    /** Clipboard memory: listens while the keyboard service runs, so copies made with the keys hidden count too. */
    private val clipHistory = ClipboardHistory(clock = System::currentTimeMillis)
    private var lastRecordedClip = -1L
    private val historyListener = ClipboardManager.OnPrimaryClipChangedListener { recordClip() }
    private var replyClipText: String? = null
    private var replyClipStamp = 0L
    private var replyDismissedStamp = -1L
    private var capabilities: FieldCapabilities = FieldPolicy.evaluate(FieldPolicy.TYPE_CLASS_TEXT, 0)
    private var pageKind = PageKind.LETTERS
    private var practiceField = false
    /** Whether a key was typed since the keyboard was shown (counted once per session). */
    private var typedThisSession = false
    private var emojiOpen = false
    private var suggestionJob: Job? = null
    private var lastSettings: KeyboardSettings? = null

    /** Per-field session: the app style in effect and any profile switch the user made. */
    private var packageName0 = ""
    private var appStyle: AppStyleRule? = null
    private var sessionProfileId: String? = null
    /** Zero-Trace snapshots live only in memory. */
    private val memorySnapshots = ArrayList<IntentSnapshot>()

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        graph = appGraph
        input = InputController(prefs = ::typingPrefs, listener = this)
        actions = ActionController(scope, actionEnvironment)
        dictation = DictationController(this) { state -> actions.showDictation(state) }

        scope.launch { graph.settings.state.filterNotNull().collect(::applySettings) }
        scope.launch { graph.themes.installed.collect { lastSettings?.let(::applySettings) } }
        scope.launch { graph.privateData.state.filterNotNull().collect { updatePrivacyChrome() } }
        scope.launch { graph.managed.collect { updatePrivacyChrome() } }
        scope.launch { actions.state.collect { updatePanelVisibility() } }
        clipboard?.addPrimaryClipChangedListener(historyListener)
        scope.launch {
            graph.transforms.refreshConfig()
            graph.transforms.refreshOrg()
        }
    }

    override fun onCreateInputView(): View {
        val context = this
        val keys = KeyboardView(context).apply { listener = this@IntentKeyIme }
        keyboardView = keys

        val panel = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val chromeState by chrome.collectAsState()
                val actionState by actions.state.collectAsState()
                ImeTheme(chromeState.palette) { ImePanel(actionState, chromeState, this@IntentKeyIme) }
            }
            visibility = View.GONE
        }
        panelView = panel

        val emoji = buildEmojiContainer()
        emojiContainer = emoji

        val frame = KeyboardFrame(context, keys).apply {
            clipChildren = false
            addView(keys)
            addView(panel)
            addView(emoji)
        }

        val topBar = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val chromeState by chrome.collectAsState()
                val actionState by actions.state.collectAsState()
                ImeTheme(chromeState.palette) { ImeTopBar(chromeState, actionState, this@IntentKeyIme) }
            }
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            // systemBars covers the IME back/switcher buttons Android draws over the keyboard window.
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.tappableElement())
            view.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            insets
        }
        rootView = root

        window.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
        }
        root.setViewTreeLifecycleOwner(this)
        root.setViewTreeSavedStateRegistryOwner(this)
        root.setViewTreeViewModelStoreOwner(this)
        lastSettings?.let { applySettings(it) }
        return root
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editorInfo = info
        capabilities = FieldPolicy.evaluate(info.inputType, info.imeOptions)
        packageName0 = info.packageName.orEmpty()
        practiceField = info.packageName == packageName &&
            info.privateImeOptions?.contains(PracticeTransformer.PRIVATE_IME_OPTION) == true
        resolveAppStyle(info)
        // Usage counts (never content): a keyboard session, and later whether anything was typed.
        // IntentKey's own practice field is setup, not real use.
        if (!restarting && !practiceField) {
            graph.usage.keyboardShown()
            graph.usageReporter.maybeSend()
        }
        typedThisSession = practiceField
        val connection = currentInputConnection
        val rawKeys = info.inputType and FieldPolicy.TYPE_MASK_CLASS == FieldPolicy.TYPE_NULL
        // A new field or app ends the editing session: its history is not carried over.
        val field = "${info.packageName}|${info.fieldId}|${info.inputType}"
        if (field != historyField) {
            editHistory.clear()
            historyField = field
        }
        recorder = connection?.let { ConnectionEditor(it, info.inputType) { char -> sendKeyChar(char) } }
            ?.let { RecordingEditor(it, editHistory, System::currentTimeMillis, ::refreshEditState) }
            ?.also {
                // Never record passwords, PINs, incognito or other sensitive fields.
                val sensitive = capabilities.isSecure || !capabilities.allowLearning || rawKeys
                it.startSession(record = !sensitive, info.initialSelStart, info.initialSelEnd)
            }
        input.editor = recorder
        refreshEditState()
        input.locale = Locale.forLanguageTag(graph.settings.current.activeLanguage)
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        actions.onFinishInput()
        dictation.dismiss()
        input.startInput(capabilities, rawKeys, action, noEnterAction, info.initialSelStart, info.initialSelEnd)
        pageKind = when (capabilities.mode) {
            KeyboardMode.NUMBER, KeyboardMode.PHONE, KeyboardMode.DATETIME -> PageKind.NUMERIC
            else -> PageKind.LETTERS
        }
        emojiOpen = false
        keyboardView?.enterAction = action.takeIf { !capabilities.multiLine && !noEnterAction && it > EditorInfo.IME_ACTION_NONE }
        chrome.update {
            it.copy(
                toolbarOpen = false,
                aiBlockedReason = capabilities.aiBlockedReason,
                practiceField = practiceField,
                strip = StripState(),
                suggested = emptyList(),
            )
        }
        updatePrivacyChrome()
        rebuildKeyboard()
        updatePanelVisibility()
        clipboard?.addPrimaryClipChangedListener(clipListener)
        recordClip()
        updateReplyClip()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        clipboard?.removePrimaryClipChangedListener(clipListener)
        input.finishInput()
        actions.onFinishInput()
        dictation.dismiss()
        suggestionJob?.cancel()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.currentState = Lifecycle.State.STARTED
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        input.editor = null
        recorder = null
        refreshEditState()
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        input.onSelectionUpdate(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        lastSettings?.let(::applySettings)
    }

    override fun onDestroy() {
        clipboard?.removePrimaryClipChangedListener(historyListener)
        clipHistory.clear()
        dictation.release()
        scope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        super.onDestroy()
    }

    // ---- Settings, policy and layout ------------------------------------------------------------

    private fun typingPrefs(): TypingPrefs {
        val settings = graph.settings.current
        val translit = transliterating(settings)
        return TypingPrefs(
            suggestions = settings.suggestions,
            autocorrect = settings.autocorrect,
            // Devanagari has no capitals; a capital would only change how a word is read.
            autoCapitalize = settings.autoCapitalize && !translit,
            doubleSpacePeriod = settings.doubleSpacePeriod,
            frenchSpacing = settings.frenchSpacing,
            transliterate = translit,
            fullStop = if (translit) script()?.fullStop else null,
        )
    }

    /** Romanized Nepali, Hindi, Bengali or Urdu typed into the language's own script. */
    private fun transliterating(settings: ai.intentkey.data.KeyboardSettings) =
        settings.activeLanguage in RomanTransliterator.LANGUAGES && settings.nativeScript

    private var transliterator: Triple<String, Map<String, String>, RomanTransliterator>? = null

    /** The converter for the active language with the user's remembered picks, rebuilt only when they change. */
    private fun script(): RomanTransliterator? {
        val language = graph.settings.current.activeLanguage
        val memory = graph.privateData.current.transliterations
        transliterator?.takeIf { it.first == language && it.second === memory }?.let { return it.third }
        return RomanTransliterator.forLanguage(language, memory)?.also { transliterator = Triple(language, memory, it) }
    }

    /** Cross-App Style Memory: the rule for this app, else for this kind of field. */
    private fun resolveAppStyle(info: EditorInfo) {
        val rules = graph.privateData.current.appStyles
        val variation = info.inputType and FieldPolicy.TYPE_MASK_VARIATION
        val fieldKey = when (variation) {
            0x30 -> "field:email" // TYPE_TEXT_VARIATION_EMAIL_SUBJECT
            0x40 -> "field:short" // TYPE_TEXT_VARIATION_SHORT_MESSAGE
            0x50 -> "field:long" // TYPE_TEXT_VARIATION_LONG_MESSAGE
            else -> null
        }
        appStyle = rules.firstOrNull { it.key == "app:" + info.packageName } ?: fieldKey?.let { key -> rules.firstOrNull { it.key == key } }
        sessionProfileId = appStyle?.profileId
    }

    private fun currentProfile(): VoiceProfile? {
        val data = graph.privateData.current
        if (!data.voiceEnabled) return null
        return data.profiles.firstOrNull { it.id == sessionProfileId } ?: data.activeProfile
    }

    private fun effectiveToolbar(settings: KeyboardSettings): List<IntentAction> =
        appStyle?.toolbarOrder?.let(IntentAction::parseOrder) ?: settings.toolbarOrder

    private fun updatePrivacyChrome() {
        val data = graph.privateData.current
        val managed = graph.managed.value
        val policy = data.org?.policy
        val orgBlocksOnline = policy?.onlineActions == OnlineActionsPolicy.DISABLED || managed.disableOnlineActions
        val zeroTraceForced = policy?.zeroTraceRequired == true || managed.requireZeroTrace
        val processor = data.serviceConfig?.processing?.processors?.firstOrNull()?.substringBefore(" (")?.substringBefore(",")
        chrome.update {
            it.copy(
                onlineOn = data.onlineActionsOn && !orgBlocksOnline,
                cloudPaused = data.cloudConsent != null && data.cloudPaused,
                hasConsent = data.cloudConsent != null && !orgBlocksOnline,
                zeroTrace = data.zeroTrace || zeroTraceForced,
                zeroTraceLocked = zeroTraceForced,
                preferOnDevice = data.preferOnDevice,
                processorName = processor,
                profileName = currentProfile()?.name,
                orgName = data.org?.name,
                toolbar = lastSettings?.let(::effectiveToolbar) ?: it.toolbar,
            )
        }
    }

    private fun applySettings(settings: KeyboardSettings) {
        val previous = lastSettings
        lastSettings = settings
        if (!settings.clipboardHistory) clipHistory.clear()
        // Native-script typing checks English words (loanwords stay as typed), so English stays loaded with it.
        val dictionaries = (settings.enabledLanguages + if (settings.enabledLanguages.any { it in RomanTransliterator.LANGUAGES }) listOf("en") else emptyList()).distinct()
        dictionaries.forEach(graph.dictionaries::preload)
        graph.dictionaries.retainOnly(dictionaries)
        input.locale = Locale.forLanguageTag(settings.activeLanguage)
        if (previous?.activeLanguage != settings.activeLanguage || previous.nativeScript != settings.nativeScript) input.refreshShift()
        val night = when (settings.theme) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        // An installed theme replaces the Light/Dark palettes; High contrast keeps priority for accessibility.
        val theme = settings.themeId.takeIf { it != DEFAULT_THEME_ID && !settings.highContrast }?.let { graph.themes.installed.value[it] }
        val palette = theme?.let(KeyboardPalette::fromTheme)
            ?: if (night) KeyboardPalette.dark(settings.highContrast) else KeyboardPalette.light(settings.highContrast)
        chrome.update {
            it.copy(
                palette = palette,
                toolbar = effectiveToolbar(settings),
                activeLanguage = settings.activeLanguage,
                largeToolbar = settings.largeToolbar,
                editBar = settings.editBar,
                oneHanded = settings.oneHanded != OneHandedMode.OFF,
            )
        }
        keyboardView?.let { view ->
            view.palette = palette
            val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            view.rowHeightPx = dp(settings.keyHeight.rowDp * if (landscape) 0.78f else 1f)
            view.spaceLabel = LanguageCatalog.byCode(settings.activeLanguage)?.nativeName.orEmpty()
            applyWidth(view, settings.oneHanded)
        }
        rootView?.setBackgroundColor(palette.background)
        emojiContainer?.setBackgroundColor(palette.background)
        if (previous == null || previous.activeLanguage != settings.activeLanguage ||
            previous.numberRow != settings.numberRow || previous.enabledLanguages != settings.enabledLanguages
        ) {
            rebuildKeyboard()
        }
        refreshSuggestions()
    }

    /** One-handed mode narrows the keys to one side; on tablets and unfolded foldables keys stay a comfortable width. */
    private fun applyWidth(view: KeyboardView, mode: OneHandedMode) {
        val screen = resources.displayMetrics.widthPixels
        val gap = (screen * 0.18f).toInt()
        val maxWidth = dp(MAX_KEYBOARD_WIDTH_DP)
        val side = if (mode == OneHandedMode.OFF && screen > maxWidth) (screen - maxWidth) / 2 else 0
        when (mode) {
            OneHandedMode.LEFT -> view.setPadding(0, view.paddingTop, gap, view.paddingBottom)
            OneHandedMode.RIGHT -> view.setPadding(gap, view.paddingTop, 0, view.paddingBottom)
            OneHandedMode.OFF -> view.setPadding(side, view.paddingTop, side, view.paddingBottom)
        }
        view.requestLayout()
    }

    private fun rebuildKeyboard() {
        val settings = graph.settings.current
        val options = LayoutOptions(
            language = settings.activeLanguage,
            mode = capabilities.mode,
            numberRow = settings.numberRow && pageKind == PageKind.LETTERS,
            showLanguageKey = settings.enabledLanguages.size > 1,
            showEmojiKey = capabilities.mode == KeyboardMode.TEXT,
        )
        val page: KeyboardPage = when (pageKind) {
            PageKind.LETTERS -> KeyboardLayouts.letters(options)
            PageKind.SYMBOLS -> KeyboardLayouts.symbols(options, more = false)
            PageKind.MORE_SYMBOLS -> KeyboardLayouts.symbols(options, more = true)
            PageKind.NUMERIC -> KeyboardLayouts.numeric(capabilities.mode)
        }
        keyboardView?.page = page
        keyboardView?.shiftState = input.shift
    }

    private fun updatePanelVisibility() {
        val panelOpen = actions.state.value.panel != Panel.None
        panelView?.visibility = if (panelOpen) View.VISIBLE else View.GONE
        emojiContainer?.visibility = if (emojiOpen && !panelOpen) View.VISIBLE else View.GONE
        keyboardView?.visibility = if (panelOpen || emojiOpen) View.INVISIBLE else View.VISIBLE
        (keyboardView?.parent as? View)?.requestLayout()
    }

    // ---- Suggestions and situation chips --------------------------------------------------------

    private fun refreshSuggestions() {
        val settings = graph.settings.current
        // Typing a word means the user is writing their own reply: the chip steps aside.
        if (chrome.value.replyClip != null && input.composingText.isNotEmpty()) hideReplyChip()
        suggestionJob?.cancel()
        val wantsWords = capabilities.allowSuggestions && (settings.suggestions || settings.autocorrect)
        val word = if (capabilities.allowSuggestions) input.wordForSuggestions() else ""
        val correction = input.lastCorrection
        val data = graph.privateData.current
        val shortcut = PhraseExpander.matchShortcut(word, data.shortcuts)
            ?.let { SuggestionSlot(it.trigger, keepsTyped = false, isAutocorrect = false, expansion = it.expansion) }
        val languages = listOf(settings.activeLanguage) + if (settings.multilingualSuggestions) settings.enabledLanguages.filter { it != settings.activeLanguage } else emptyList()
        val engines = graph.dictionaries.engines(languages)
        val draft = if (settings.situationChips && capabilities.allowAiActions) readDraftForSituation() else null

        val converter = if (transliterating(settings)) script() else null
        if (converter != null && capabilities.allowSuggestions && word.isNotEmpty()) {
            // Native script candidates; English words the lexicon doesn't know stay as typed.
            val english = graph.dictionaries.engine("en")
            val kept = data.protectedWords.mapTo(HashSet()) { it.lowercase() }
            val before = input.editor?.textBeforeCursor(48)?.toString().orEmpty().dropLast(word.length).trimEnd()
            val sentenceStart = before.isEmpty() || before.last() in ".!?।۔؟\n"
            val suggest = { typed: String ->
                converter.suggest(typed, { w -> english?.suggest(w, emptySet(), false)?.typedIsValid == true }, kept, sentenceStart)
            }
            input.suggest = suggest
            suggestionJob = scope.launch {
                // Right after start the English list may still be loading; wait so "meeting" isn't converted.
                val loaded = english ?: graph.dictionaries.awaitEngine("en")
                val result = withContext(Dispatchers.Default) {
                    converter.suggest(word, { w -> loaded?.suggest(w, emptySet(), false)?.typedIsValid == true }, kept, sentenceStart)
                }
                input.latestSuggestions = result
                chrome.update { it.copy(strip = StripState.from(result, true, input.lastCorrection, shortcut)) }
                updateSituation(draft, null)
            }
            return
        }
        if (!wantsWords || word.isEmpty() || engines.isEmpty()) {
            input.latestSuggestions = null
            input.suggest = null
            chrome.update { it.copy(strip = StripState(listOfNotNull(shortcut), correction)) }
            updateSituation(draft, engines.firstOrNull()?.second)
            return
        }
        val userWords = data.protectedWords
        val allowAutocorrect = capabilities.allowAutocorrect && settings.autocorrect
        val suggest = { typed: String -> mergeSuggestions(engines.map { it.second.suggest(typed, userWords, allowAutocorrect) }) }
        input.suggest = suggest
        suggestionJob = scope.launch {
            val result = withContext(Dispatchers.Default) { suggest(word) }
            input.latestSuggestions = result
            chrome.update { it.copy(strip = StripState.from(result, settings.suggestions, input.lastCorrection, shortcut)) }
            updateSituation(draft, engines.firstOrNull()?.second)
        }
    }

    /**
     * Multilingual suggestions: the active language leads; autocorrect only fires when no enabled
     * language recognises the word, so a valid Spanish word is never "corrected" into English.
     */
    private fun mergeSuggestions(results: List<SuggestionResult>): SuggestionResult {
        val primary = results.first()
        if (results.size == 1) return primary
        val validSomewhere = results.any { it.typedIsValid }
        val candidates = results.flatMap { it.candidates }.sortedByDescending { it.score }.distinctBy { it.text.lowercase() }.take(3)
        return primary.copy(
            typedIsValid = validSomewhere,
            autocorrect = if (validSomewhere && !primary.typedIsValid) null else primary.autocorrect,
            candidates = candidates,
        )
    }

    private fun readDraftForSituation(): String? {
        val editor = input.editor ?: return null
        val before = editor.textBeforeCursor(SITUATION_WINDOW)?.toString() ?: return null
        val after = editor.textAfterCursor(SITUATION_WINDOW)?.toString().orEmpty()
        return (before + after).takeIf { it.isNotBlank() }
    }

    private fun updateSituation(draft: String?, engine: ai.intentkey.core.predict.SuggestionEngine?) {
        if (draft == null) {
            chrome.update { it.copy(suggested = emptyList()) }
            return
        }
        scope.launch {
            val unknown = withContext(Dispatchers.Default) {
                engine?.let { e ->
                    Regex("""[\p{L}'’]{2,}""").findAll(draft).take(60).count { !e.suggest(it.value, emptySet(), false).typedIsValid }
                }
            }
            val variation = (editorInfo?.inputType ?: 0) and FieldPolicy.TYPE_MASK_VARIATION
            val suggestions = SituationAdvisor.suggest(DraftSignals(draft, unknown, formalField = variation == 0x30))
            chrome.update { it.copy(suggested = suggestions) }
        }
    }

    // ---- InputController.Listener -------------------------------------------------------------

    override fun onShiftChanged(state: ShiftState) {
        keyboardView?.shiftState = state
        if (isTalkBackOn()) {
            keyboardView?.announceForAccessibility(
                getString(
                    when (state) {
                        ShiftState.OFF -> R.string.announce_shift_off
                        ShiftState.ONCE -> R.string.announce_shift_on
                        ShiftState.LOCKED -> R.string.announce_caps_on
                    },
                ),
            )
        }
    }

    override fun onContextChanged() = refreshSuggestions()

    override fun onWordKept(word: String) = graph.privateData.protectWord(word)

    override fun onUserActivity() = actions.onUserActivity()

    override fun onHostChanged() {
        recorder?.hostChanged()
    }

    private fun refreshEditState() {
        val rec = recorder
        chrome.update {
            it.copy(
                canUndo = rec?.canUndo == true,
                canRedo = rec?.canRedo == true,
                historyAvailable = rec?.recording == true,
            )
        }
    }

    // ---- Smart Reply ----------------------------------------------------------------------------

    /**
     * Offers Reply for a message copied in the last few minutes. Only local checks run here; the
     * text is sent nowhere until the user taps the chip.
     */
    private fun updateReplyClip() {
        val clip = if (capabilities.allowAiActions && !practiceField) readClip(maxAgeMs = REPLY_CLIP_WINDOW_MS) else null
        replyClipText = clip?.first
        replyClipStamp = clip?.second ?: 0L
        val preview = clip?.first?.let { text -> text.replace(Regex("\\s+"), " ").let { if (it.length > 28) it.take(27).trimEnd() + "…" else it } }
        chrome.update { it.copy(replyClip = preview) }
    }

    /** Adds the current copy to clipboard memory (when on); sensitive copies are never kept. */
    private fun recordClip() {
        if (!graph.settings.current.clipboardHistory) return
        val clip = readClip(maxAgeMs = null, maxChars = CLIP_HISTORY_MAX_CHARS, honorDismissal = false) ?: return
        if (clip.second == lastRecordedClip) return
        lastRecordedClip = clip.second
        clipHistory.add(clip.first, clip.second.takeIf { it > 0 } ?: System.currentTimeMillis())
        actions.refreshClipboard()
    }

    /** The clipboard's text and copy time, unless it's stale, dismissed, sensitive or too long. */
    private fun readClip(maxAgeMs: Long?, maxChars: Int = currentMaxChars(), honorDismissal: Boolean = true): Pair<String, Long>? {
        val manager = clipboard ?: return null
        val description = manager.primaryClipDescription ?: return null
        if (Build.VERSION.SDK_INT >= 33 && description.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
        if (!description.hasMimeType("text/*")) return null
        val stamp = description.timestamp
        if (maxAgeMs != null && ((honorDismissal && stamp == replyDismissedStamp) || System.currentTimeMillis() - stamp > maxAgeMs)) return null
        val text = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: return null
        if (text.length < 2 || text.length > maxChars || looksSensitive(text)) return null
        return text to stamp
    }

    /** One-time codes, card numbers and password-like strings are never offered. */
    private fun looksSensitive(text: String): Boolean =
        Regex("^\\d{4,8}$").matches(text) ||
            Regex("(?:\\d[ -]?){13,19}").containsMatchIn(text) ||
            (!text.contains(' ') && text.length in 8..64 && text.any { it.isDigit() } && text.any { it.isLetter() } && text.any { !it.isLetterOrDigit() })

    private fun currentMaxChars() = graph.privateData.current.serviceConfig?.maxChars ?: DEFAULT_MAX_CHARS

    private fun hideReplyChip() {
        replyDismissedStamp = replyClipStamp
        replyClipText = null
        chrome.update { it.copy(replyClip = null) }
    }

    override fun onReplyChip() {
        val text = replyClipText ?: return
        hideReplyChip()
        closeEmoji()
        actions.onSmartReply(text)
    }

    override fun onDismissReplyChip() = hideReplyChip()

    override fun onSmartReplyTool() {
        closeEmoji()
        // A message copied in the last few minutes is what's being replied to; an older copy is
        // usually unrelated, so then the reply comes from the typed words alone.
        val text = if (capabilities.allowAiActions && !practiceField) readClip(maxAgeMs = REPLY_TOOL_CLIP_WINDOW_MS, honorDismissal = false)?.first else null
        hideReplyChip()
        actions.onSmartReply(text ?: if (practiceField) PRACTICE_REPLY_MESSAGE else null)
    }

    override fun onOpenImages() {
        closeEmoji()
        actions.onOpenImages()
    }

    override fun onInsertImage(path: String) = actions.onInsertImage(path)

    override fun onOpenImageStudio() {
        actions.onClose()
        val intent = Intent(this, ai.intentkey.ui.MainActivity::class.java)
            .putExtra(ai.intentkey.ui.MainActivity.EXTRA_DESTINATION, ai.intentkey.ui.Routes.IMAGES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    override fun onReplyTone(tone: ai.intentkey.core.action.ReplyTone) = actions.onReplyTone(tone)
    override fun onReplyRelationship(relationship: ai.intentkey.core.action.Relationship) = actions.onReplyRelationship(relationship)
    override fun onReplyScript(script: String) = actions.onReplyScript(script)
    override fun onRetryReply() = actions.onRetryReply()
    override fun onInsertReply(index: Int) = actions.onInsertReply(index)

    // ---- Write for me, web answers, clipboard memory -----------------------------------------------

    override fun onWriteForMe() {
        closeEmoji()
        actions.onWriteForMe()
    }

    override fun onWriteKind(kind: ai.intentkey.core.action.ComposeKind) = actions.onWriteKind(kind)
    override fun onWriteScript(script: String) = actions.onWriteScript(script)
    override fun onRetryWrite() = actions.onRetryWrite()
    override fun onInsertWrite() = actions.onInsertWrite()
    override fun onCopyWriteSubject() = actions.onCopyWriteSubject()

    override fun onResearch() {
        closeEmoji()
        actions.onResearch()
    }

    override fun onRetryResearch() = actions.onRetryResearch()
    override fun onInsertResearch() = actions.onInsertResearch()
    override fun onCopyResearch() = actions.onCopyResearch()
    override fun onOpenSource(url: String) = actions.onOpenSource(url)

    override fun onOpenClipboard() {
        closeEmoji()
        recordClip()
        actions.onOpenClipboard()
    }

    override fun onInsertClip(text: String) = actions.onInsertClip(text)
    override fun onPinClip(text: String) = actions.onPinClip(text)
    override fun onUnpinClip(id: String) = actions.onUnpinClip(id)
    override fun onForgetClip(id: Long) = actions.onForgetClip(id)
    override fun onClearClips() = actions.onClearClips()

    override fun onAskAi() {
        closeEmoji()
        actions.onAskAi()
    }

    override fun onAskMode(mode: ai.intentkey.core.action.AskMode) = actions.onAskMode(mode)
    override fun onRetryAsk() = actions.onRetryAsk()
    override fun onInsertAnswer() = actions.onInsertAnswer()
    override fun onCopyAnswer() = actions.onCopyAnswer()
    override fun onRateAnswer(helpful: Boolean) = actions.onRateAnswer(helpful)
    override fun onContinueInApp() = actions.onContinueInApp()
    override fun onAddAskTask(index: Int) = actions.onAddAskTask(index)

    override fun onPlanTasks() {
        closeEmoji()
        actions.onPlanTasks()
    }

    override fun onRetryTasks() = actions.onRetryTasks()
    override fun onAddPlanned(index: Int) = actions.onAddPlanned(index)
    override fun onAddAllPlanned() = actions.onAddAllPlanned()

    override fun onDictationWrite(text: String) {
        dictation.dismiss()
        actions.onWriteForMe(dictated = text)
    }

    // ---- Undo, redo, Text History ---------------------------------------------------------------

    override fun onEditUndo() {
        val rec = recorder ?: return
        input.commitPendingWord()
        val undoingInsert = actions.state.value.inserted != null
        when (rec.undo()) {
            HistoryResult.DONE -> {
                input.noteExternalEdit(rec.cursor)
                if (undoingInsert) actions.onInsertUndoneElsewhere()
                actions.showNotice(Notice.UNDONE)
            }
            HistoryResult.BLOCKED -> actions.showNotice(Notice.UNDO_FAILED)
            HistoryResult.NOTHING -> Unit
        }
    }

    override fun onEditRedo() {
        val rec = recorder ?: return
        input.commitPendingWord()
        when (rec.redo()) {
            HistoryResult.DONE -> {
                input.noteExternalEdit(rec.cursor)
                actions.showNotice(Notice.REDONE)
            }
            HistoryResult.BLOCKED -> actions.showNotice(Notice.REDO_FAILED)
            HistoryResult.NOTHING -> Unit
        }
    }

    override fun onOpenHistory() {
        closeEmoji()
        actions.onOpenHistory()
    }

    override fun onAiEdit() {
        closeEmoji()
        if (capabilities.aiBlockedReason != null) return onToggleToolbar() // Explains why AI isn't available here.
        chrome.update { it.copy(toolbarOpen = true) }
        actions.onMoreTapped()
    }

    override fun onPreviewVersion(id: Long) = actions.onPreviewVersion(id)
    override fun onConfirmRestore() = actions.onConfirmRestore()
    override fun onCancelRestore() = actions.onCancelRestore()

    // ---- KeyboardView.Listener ----------------------------------------------------------------

    override fun onKey(code: KeyCode, text: String?) {
        if (!typedThisSession) {
            typedThisSession = true
            graph.usage.typed()
        }
        when (code) {
            is KeyCode.Text -> input.onText(text ?: code.value)
            KeyCode.Space -> input.onSpace()
            KeyCode.Delete -> input.onDelete()
            KeyCode.Enter -> input.onEnter()
            KeyCode.Shift -> input.onShiftTap()
            KeyCode.Symbols -> switchPage(PageKind.SYMBOLS, R.string.announce_symbols)
            KeyCode.MoreSymbols -> switchPage(PageKind.MORE_SYMBOLS, R.string.key_more_symbols)
            KeyCode.Letters -> switchPage(PageKind.LETTERS, R.string.announce_letters)
            KeyCode.Language -> cycleLanguage()
            KeyCode.Emoji -> openEmoji()
        }
    }

    override fun onKeyLongPress(code: KeyCode): Boolean = when (code) {
        KeyCode.Space, KeyCode.Language -> {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
            true
        }
        KeyCode.Shift -> {
            input.onShiftLongPress()
            true
        }
        else -> false
    }

    @Suppress("DEPRECATION") // FLAG_IGNORE_GLOBAL_SETTING still applies to the keyboard's own On setting.
    override fun onKeyFeedback(code: KeyCode) {
        val settings = graph.settings.current
        when (settings.haptics) {
            HapticsMode.OFF -> Unit
            HapticsMode.SYSTEM -> keyboardView?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            HapticsMode.ON -> keyboardView?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        }
        if (settings.sound) {
            val effect = when (code) {
                KeyCode.Delete -> AudioManager.FX_KEYPRESS_DELETE
                KeyCode.Space -> AudioManager.FX_KEYPRESS_SPACEBAR
                KeyCode.Enter -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            getSystemService(AudioManager::class.java)?.playSoundEffect(effect, -1f)
        }
    }

    override fun describeKey(key: KeyDef): String = when (key.code) {
        KeyCode.Shift -> getString(
            when (input.shift) {
                ShiftState.OFF -> R.string.key_shift
                ShiftState.ONCE -> R.string.key_shift_on
                ShiftState.LOCKED -> R.string.key_caps
            },
        )
        KeyCode.Delete -> getString(R.string.key_delete)
        KeyCode.Space -> getString(R.string.key_space) + ", " + (LanguageCatalog.byCode(graph.settings.current.activeLanguage)?.englishName ?: "")
        KeyCode.Symbols -> getString(R.string.key_symbols)
        KeyCode.MoreSymbols -> getString(R.string.key_more_symbols)
        KeyCode.Letters -> getString(R.string.key_letters)
        KeyCode.Language -> getString(R.string.key_language)
        KeyCode.Emoji -> getString(R.string.key_emoji)
        KeyCode.Enter -> getString(
            when (keyboardView?.enterAction) {
                EditorInfo.IME_ACTION_SEARCH -> R.string.key_search
                EditorInfo.IME_ACTION_SEND -> R.string.key_send
                EditorInfo.IME_ACTION_GO -> R.string.key_go
                EditorInfo.IME_ACTION_NEXT -> R.string.key_next
                EditorInfo.IME_ACTION_PREVIOUS -> R.string.key_previous
                EditorInfo.IME_ACTION_DONE -> R.string.key_done
                else -> R.string.key_enter
            },
        )
        is KeyCode.Text -> key.label
    }

    private fun switchPage(kind: PageKind, announcement: Int) {
        pageKind = kind
        rebuildKeyboard()
        if (isTalkBackOn()) keyboardView?.announceForAccessibility(getString(announcement))
    }

    private fun cycleLanguage() {
        val settings = graph.settings.current
        val languages = settings.enabledLanguages
        if (languages.size < 2) return
        val next = languages[(languages.indexOf(settings.activeLanguage) + 1) % languages.size]
        input.commitPendingWord()
        graph.settings.launchUpdate { it.copy(activeLanguage = next) }
        if (pageKind != PageKind.NUMERIC) pageKind = PageKind.LETTERS
        if (isTalkBackOn()) {
            keyboardView?.announceForAccessibility(getString(R.string.announce_language, LanguageCatalog.byCode(next)?.englishName ?: next))
        }
    }

    // ---- Emoji --------------------------------------------------------------------------------

    private fun buildEmojiContainer(): View {
        val themed = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_DayNight)
        val picker = EmojiPickerView(themed).apply {
            setOnEmojiPickedListener { item -> input.insertVerbatim(item.emoji) }
        }
        val abc = TextView(this).apply {
            text = if (graph.settings.current.activeLanguage == "ar") "أ ب ت" else "ABC"
            contentDescription = getString(R.string.ime_back_to_keyboard)
            gravity = Gravity.CENTER
            textSize = 15f
            setPadding(dp(20f), 0, dp(20f), 0)
            setOnClickListener { closeEmoji() }
        }
        val delete = ImageButton(this).apply {
            setImageResource(R.drawable.ic_key_delete)
            contentDescription = getString(R.string.key_delete)
            background = null
            setOnClickListener { input.onDelete() }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(abc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(View(this@IntentKeyIme), LinearLayout.LayoutParams(0, 1, 1f))
            addView(delete, LinearLayout.LayoutParams(dp(56f), ViewGroup.LayoutParams.MATCH_PARENT))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(picker, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)))
            tag = listOf(abc, delete)
        }
    }

    private fun openEmoji() {
        input.commitPendingWord()
        actions.onClose()
        emojiOpen = true
        val palette = chrome.value.palette
        @Suppress("UNCHECKED_CAST")
        (emojiContainer?.tag as? List<View>)?.let { (abc, delete) ->
            (abc as TextView).setTextColor(palette.label)
            (delete as ImageButton).setColorFilter(palette.label)
        }
        updatePanelVisibility()
    }

    private fun closeEmoji() {
        emojiOpen = false
        updatePanelVisibility()
    }

    // ---- ImeUiCallbacks -----------------------------------------------------------------------

    override fun onToggleToolbar() {
        if (capabilities.aiBlockedReason != null) {
            actions.onActionTapped(IntentAction.FIX) // Shows why actions are unavailable here.
            return
        }
        val current = actions.state.value
        if (current.notice != null || current.inserted != null) {
            // A notice or undo offer covers the toolbar; the button dismisses it and shows the actions.
            actions.onUserActivity()
            chrome.update { it.copy(toolbarOpen = true) }
            return
        }
        chrome.update { it.copy(toolbarOpen = !it.toolbarOpen) }
    }

    override fun onAction(action: IntentAction) {
        closeEmoji()
        actions.onActionTapped(action)
    }

    override fun onMore() = actions.onMoreTapped()

    override fun onSuggestion(slot: SuggestionSlot) {
        if (slot.expansion != null) {
            val expansion = PhraseExpander.expand(slot.expansion, ZonedDateTime.now(), Locale.forLanguageTag(graph.settings.current.activeLanguage))
            input.onSuggestion(expansion.text, keptAsTyped = false)
            if (expansion.cursor < expansion.text.length) {
                val end = input.selectionStart
                val target = end - 1 - (expansion.text.length - expansion.cursor) // A space follows the expansion.
                input.editor?.setSelection(target, target)
            }
        } else {
            val typed = input.composingText
            // A Devanagari spelling the user picks over the first choice is remembered (not in private fields).
            if (transliterating(graph.settings.current) && !slot.keepsTyped && !slot.isAutocorrect && typed.isNotEmpty() && capabilities.allowLearning) {
                script()?.let { graph.privateData.rememberTransliteration(RomanTransliterator.memoryKey(it.language, it.key(typed)), slot.text) }
            }
            input.onSuggestion(slot.text, keptAsTyped = slot.keepsTyped)
        }
    }

    override fun onUndoCorrection() = input.onUndoCorrection()
    override fun onCancelLoading() = actions.onCancelLoading()
    override fun onUndoInsert() {
        // The notice's Undo and the editing bar's Undo are the same step when history is on.
        if (recorder?.canUndo == true && recorder?.newestStepKind == ai.intentkey.core.history.EditKind.REPLACE) onEditUndo()
        else actions.onUndoInsert()
    }
    override fun onOpenRecovery() = actions.onOpenRecovery()

    override fun onAllowOnline(action: IntentAction) {
        scope.launch {
            val policy = graph.privateData.current.serviceConfig?.processing?.policyVersion ?: CONSENT_POLICY_FALLBACK
            graph.privateData.grantConsent(policy, System.currentTimeMillis())
            actions.onConsentGranted(action)
        }
    }

    override fun onPrivacyDetails() = openApp(MainActivity.DESTINATION_PRIVACY)

    override fun onOpenEditor() {
        actions.onClose()
        startActivity(Intent(this, EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    override fun onOpenApp() = openApp(null)

    private fun openApp(destination: String?) {
        actions.onClose()
        startActivity(
            Intent(this, MainActivity::class.java)
                .apply { if (destination != null) putExtra(MainActivity.EXTRA_DESTINATION, destination) }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    override fun onTranslateChanged(prefs: TranslationPrefs, registerId: String?) = actions.onTranslateChanged(prefs, registerId)
    override fun onTranslateConfirmed(prefs: TranslationPrefs, registerId: String?) = actions.onTranslateConfirmed(prefs, registerId)
    override fun onSimplifyChanged(level: Int) = actions.onSimplifyChanged(level)
    override fun onSimplifyConfirmed(level: Int) = actions.onSimplifyConfirmed(level)
    override fun onOpenTones() = actions.onActionTapped(IntentAction.TONE)
    override fun onToneChosen(preset: TonePreset) = actions.onToneChosen(preset)
    override fun onInsert() = actions.onInsert()
    override fun onCopy() = actions.onCopy()
    override fun onRetry() = actions.onRetry()
    override fun onUseOnline() = actions.onUseOnline()
    override fun onClosePanel() = actions.onClose()
    override fun onUseWholeMessage() = actions.onUseWholeMessage()
    override fun onChangeTranslationSource() = actions.onChangeTranslationSource()
    override fun onToggleReceipt() = actions.onToggleReceipt()
    override fun onKeepPhrase(phrase: String) = actions.onKeepPhrase(phrase)
    override fun onCloserToVoice() = actions.onCloserToVoice()
    override fun onShareDiff() = actions.onShareDiff()
    override fun onOpenAnchors() = actions.onOpenAnchors()
    override fun onToggleAnchorToken(index: Int) = actions.onToggleAnchorToken(index)
    override fun onClearAnchors() = actions.onClearAnchors()
    override fun onSaveAnchors() = actions.onSaveAnchors()
    override fun onCheckClarityOnline() = actions.onCheckClarityOnline()
    override fun onApplyClarification(index: Int, option: String) = actions.onApplyClarification(index, option)
    override fun onRestoreSnapshot(id: String) = actions.onRestoreSnapshot(id)
    override fun onDeleteSnapshot(id: String) = actions.onDeleteSnapshot(id)
    override fun onOpenPhrases() = actions.onOpenPhrases()
    override fun onInsertPhrase(text: String) = actions.onInsertPhrase(text)
    override fun onParkDraft() = actions.onParkDraft()
    override fun onDeleteParked(id: String) = actions.onDeleteParked(id)
    override fun onOpenAppStyle() = actions.onOpenAppStyle(currentProfile()?.id ?: sessionProfileId)
    override fun onAppStyleChanged(profileId: String?, registerId: String?) = actions.onAppStyleChanged(profileId, registerId)
    override fun onSaveAppStyle() = actions.onSaveAppStyle()

    override fun onToggleZeroTrace() {
        scope.launch { graph.privateData.setZeroTrace(!graph.privateData.current.zeroTrace) }
        actions.onClose()
    }

    override fun onTogglePause() {
        scope.launch { graph.privateData.setPaused(!graph.privateData.current.cloudPaused) }
        actions.onClose()
    }

    override fun onCycleProfile() {
        val data = graph.privateData.current
        if (data.profiles.size < 2) return actions.onOpenAppStyle(currentProfile()?.id)
        val current = currentProfile()?.id
        val next = data.profiles[(data.profiles.indexOfFirst { it.id == current } + 1) % data.profiles.size]
        sessionProfileId = next.id
        updatePrivacyChrome()
        if (isTalkBackOn()) rootView?.announceForAccessibility(getString(R.string.ime_profile_now, next.name))
    }

    override fun onToggleOneHanded() {
        actions.onClose()
        graph.settings.launchUpdate {
            it.copy(oneHanded = if (it.oneHanded == OneHandedMode.OFF) OneHandedMode.RIGHT else OneHandedMode.OFF)
        }
    }

    override fun onEmoji() = openEmoji()

    override fun onDictate() {
        input.commitPendingWord()
        closeEmoji()
        val data = graph.privateData.current
        dictation.start(
            language = graph.settings.current.activeLanguage,
            allowOnline = data.allowOnlineSpeech,
            disabledByPolicy = graph.managed.value.disableDictation,
        )
    }

    override fun onDictationStop() = dictation.stop(cancel = false)
    override fun onDictationCancel() = dictation.dismiss()

    override fun onDictationInsert(text: String) {
        dictation.dismiss()
        input.insertVerbatim(text)
    }

    override fun onDictationCleanLocal() {
        val review = dictation.state as? DictationState.Review ?: return
        dictation.setReview(review.copy(cleaned = SpeechCleanup.clean(review.transcript, graph.settings.current.activeLanguage)))
    }

    override fun onDictationCleanOnline() {
        val review = dictation.state as? DictationState.Review ?: return
        dictation.setReview(review.copy(cleaning = true))
        scope.launch {
            val outcome = graph.transforms.transform(TransformRequest(IntentAction.CLEANUP, review.transcript, graph.settings.current.activeLanguage))
            val latest = dictation.state as? DictationState.Review ?: return@launch
            when (outcome) {
                is TransformOutcome.Success -> dictation.setReview(latest.copy(cleaned = outcome.response.text, cleaning = false))
                is TransformOutcome.Failure -> {
                    dictation.setReview(latest.copy(cleaning = false))
                    actions.showDictation(null)
                    actions.onActionTappedFailure(IntentAction.CLEANUP, outcome.error)
                }
            }
        }
    }

    override fun onDictationAllowMic() {
        dictation.dismiss()
        startActivity(Intent(this, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onDictationAllowOnline() {
        scope.launch {
            graph.privateData.setAllowOnlineSpeech(true)
            onDictate()
        }
    }

    // ---- Action environment -------------------------------------------------------------------

    private val actionEnvironment = object : ActionController.Environment {
        override val editor: Editor? get() = input.editor
        override val capabilities: FieldCapabilities get() = this@IntentKeyIme.capabilities
        override val selection: Pair<Int, Int> get() = input.selectionStart to input.selectionEnd
        override val activeLanguage: String get() = graph.settings.current.activeLanguage
        override val lockSettings: LockSettings get() = graph.privateData.current.lock.toLockSettings()
        override val voiceProfile: VoiceProfile? get() = currentProfile()
        override val sessionRegister: String? get() = appStyle?.registerId
        override val glossary: List<GlossaryItem> get() = graph.privateData.current.glossary
        override val maxChars: Int get() = graph.privateData.current.serviceConfig?.maxChars ?: DEFAULT_MAX_CHARS
        override val hasConsent: Boolean get() = chrome.value.hasConsent
        override val onlineAllowed: Boolean get() = chrome.value.onlineOn
        override val zeroTrace: Boolean get() = chrome.value.zeroTrace
        override val preferOnDevice: Boolean get() = graph.privateData.current.preferOnDevice
        override val translation: TranslationPrefs get() = graph.settings.current.translation
        override val simplifyLevel: Int get() = graph.settings.current.simplifyLevel
        override val preserveScripts: Boolean get() = graph.settings.current.preserveScripts
        override val preserveLoanwords: Boolean get() = graph.settings.current.preserveLoanwords
        override val isPracticeField: Boolean get() = practiceField
        override val packageName: String get() = packageName0
        override val appLabel: String get() = appLabelFor(packageName0)

        override fun transformer(): Transformer = if (practiceField) PracticeTransformer() else graph.transforms

        override fun imagePaths(): List<String> = graph.images.images.value.map { it.absolutePath }

        override fun insertImage(path: String): Boolean = runCatching { insertImageOrCopy(path) }.getOrElse { false }

        private fun insertImageOrCopy(path: String): Boolean {
            val file = File(path)
            // IntentKey's own provider; this object's packageName is the app being typed into.
            val uri = FileProvider.getUriForFile(this@IntentKeyIme, "${this@IntentKeyIme.packageName}.share", file)
            val info = editorInfo
            val connection = currentInputConnection
            val accepts = info != null && androidx.core.view.inputmethod.EditorInfoCompat.getContentMimeTypes(info)
                .any { android.content.ClipDescription.compareMimeTypes("image/png", it) }
            if (accepts && connection != null) {
                val content = androidx.core.view.inputmethod.InputContentInfoCompat(uri, android.content.ClipDescription(file.name, arrayOf("image/png")), null)
                val flags = if (Build.VERSION.SDK_INT >= 25) androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION else 0
                if (Build.VERSION.SDK_INT < 25) grantUriPermission(info!!.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (androidx.core.view.inputmethod.InputConnectionCompat.commitContent(connection, info!!, content, flags, null)) return true
            }
            // The app doesn't take images from keyboards: put it on the clipboard to paste.
            clipboard?.setPrimaryClip(ClipData.newUri(contentResolver, getString(R.string.app_name), uri))
            return false
        }

        override suspend fun reply(request: ai.intentkey.core.action.ReplyRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ReplyResponse> =
            if (practiceField) {
                // The practice box never goes online: sample replies show how Reply works.
                ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.ReplyResponse(PRACTICE_REPLIES))
            } else {
                graph.transforms.reply(request)
            }

        override suspend fun compose(request: ai.intentkey.core.action.ComposeRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ComposeResponse> =
            if (practiceField) {
                ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.ComposeResponse(body = PRACTICE_DRAFT))
            } else {
                graph.transforms.compose(request)
            }

        override suspend fun research(request: ai.intentkey.core.action.ResearchRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ResearchResponse> =
            if (practiceField) {
                ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.ResearchResponse(PRACTICE_ANSWER))
            } else {
                graph.transforms.research(request)
            }

        override suspend fun ask(request: ai.intentkey.core.action.AskRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.AskResponse> =
            if (practiceField) {
                ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.AskResponse(getString(R.string.ask_practice_answer)))
            } else {
                graph.transforms.ask(request)
            }

        override suspend fun plan(request: ai.intentkey.core.action.PlanRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.PlanResponse> =
            if (practiceField) {
                ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.PlanResponse(tasks = listOf(ai.intentkey.core.action.PlannedTask(getString(R.string.tasks_practice_task), LocalDate.now().plusDays(1).toString(), "09:30"))))
            } else {
                graph.transforms.plan(request)
            }

        override suspend fun addTasks(tasks: List<ai.intentkey.core.action.PlannedTask>) {
            if (!practiceField) graph.taskService.addPlanned(tasks)
        }

        override fun schedule(): List<ai.intentkey.core.action.ScheduleItem> =
            ai.intentkey.core.planner.Planner.schedule(graph.privateData.current.tasks, LocalDate.now())

        override fun recentClip(): String? =
            if (capabilities.allowAiActions && !practiceField) readClip(maxAgeMs = REPLY_CLIP_WINDOW_MS, honorDismissal = false)?.first else null

        override fun rateAi(feature: String, helpful: Boolean) {
            if (!practiceField) scope.launch { graph.transforms.rateAi(feature, helpful) }
        }

        override fun openAssistant(prompt: String) {
            graph.assistant.queue(prompt)
            val intent = Intent(this@IntentKeyIme, ai.intentkey.ui.MainActivity::class.java)
                .putExtra(ai.intentkey.ui.MainActivity.EXTRA_DESTINATION, ai.intentkey.ui.Routes.ASSISTANT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            runCatching { startActivity(intent) }
        }

        override fun clipboard(): Triple<List<ClipboardHistory.Clip>, List<ai.intentkey.data.PinnedClip>, Boolean> {
            val enabled = graph.settings.current.clipboardHistory
            return Triple(if (enabled) clipHistory.recent() else emptyList(), graph.privateData.current.pinnedClips.filter { it.pinned }, enabled)
        }

        override suspend fun pinClip(text: String) = graph.privateData.pinClip(text).let { }
        override suspend fun unpinClip(id: String) = graph.privateData.unpinClip(id).let { }
        override fun forgetClip(id: Long) = clipHistory.remove(id)
        override fun clearClips() = clipHistory.clear()
        override fun insertVerbatim(text: String) = input.insertVerbatim(text)

        override fun openUrl(url: String) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        override fun onDeviceEngine(action: IntentAction, language: String): OnDeviceEngine? = when {
            graph.nano.supports(action, language) -> OnDeviceEngine.GEMINI_NANO
            LocalModels.available(action, language) -> OnDeviceEngine.RULES
            else -> null
        }

        override suspend fun localTransform(engine: OnDeviceEngine, action: IntentAction, text: String, language: String): String? =
            when (engine) {
                OnDeviceEngine.GEMINI_NANO -> graph.nano.run(action, text, language)
                OnDeviceEngine.RULES -> when (action) {
                    IntentAction.FIX -> graph.dictionaries.engine(language)?.let { LocalFixer(it).fix(text) }
                    IntentAction.CLEANUP -> SpeechCleanup.clean(text, language)
                    else -> null
                }
            }

        private fun allowedLanguage(code: String): Boolean {
            val org = graph.privateData.current.org?.policy?.allowedLanguages.orEmpty()
            val managed = graph.managed.value.allowedLanguages
            return (org.isEmpty() || code in org) && (managed.isEmpty() || code in managed)
        }

        override fun supportsRewrite(language: String): Boolean {
            if (!allowedLanguage(language)) return false
            val fromService = graph.privateData.current.serviceConfig?.rewriteLanguages
            return fromService?.contains(language) ?: (LanguageCatalog.byCode(language)?.has(Capability.REWRITE) == true)
        }

        override fun translationSources(): List<String> = pairs().map { it.first }.distinct()

        override fun translationTargets(source: String): List<String> =
            if (source == ActionController.AUTO) pairs().map { it.second }.distinct()
            else pairs().filter { it.first == source }.map { it.second }

        override fun previewTargets(source: String): Set<String> {
            val preview = graph.privateData.current.serviceConfig?.previewPairs?.mapNotNull { if (it.size == 2) it[0] to it[1] else null }
                ?: LanguageCatalog.previewPairs.toList()
            return preview.filter { source == ActionController.AUTO || it.first == source }.map { it.second }.toSet() -
                stablePairs().filter { source == ActionController.AUTO || it.first == source }.map { it.second }.toSet()
        }

        override fun registersFor(language: String): List<CulturalRegister> =
            CulturalRegisters.forLanguage(language, graph.privateData.current.serviceConfig?.rewriteLanguages ?: listOf("en", "es", "fr", "de"))

        override fun saveTranslation(prefs: TranslationPrefs) = graph.settings.launchUpdate { it.copy(translation = prefs) }
        override fun saveSimplifyLevel(level: Int) = graph.settings.launchUpdate { it.copy(simplifyLevel = level) }
        override fun tonePresets(): List<TonePreset> = graph.privateData.current.allTonePresets
        override fun profiles(): List<VoiceProfile> = graph.privateData.current.profiles

        override fun saveAppStyle(key: String, label: String, profileId: String?, registerId: String?) {
            val rule = AppStyleRule(key, label, profileId, registerId, appStyle?.toolbarOrder)
            appStyle = rule
            scope.launch { graph.privateData.saveAppStyle(rule) }
        }

        override fun phrases(): List<Phrase> = graph.privateData.current.phrases

        override fun orgPhrases(): Pair<String?, List<Phrase>> {
            val org = graph.privateData.current.org ?: return null to emptyList()
            return org.name to org.policy.phrases.mapIndexed { i, p -> Phrase("org:$i", p.title, p.text) }
        }

        override fun parkedDrafts(): List<ParkedDraft> = graph.privateData.current.parkedDrafts
        override fun park(text: String) { scope.launch { graph.privateData.parkDraft(text) } }
        override fun deleteParked(id: String) { scope.launch { graph.privateData.deleteParked(id) } }

        override fun insertAtCursor(text: String) {
            val expansion = PhraseExpander.expand(text, ZonedDateTime.now(), locale())
            input.insertVerbatim(expansion.text)
            if (expansion.cursor < expansion.text.length) {
                val target = input.selectionStart - (expansion.text.length - expansion.cursor)
                input.editor?.setSelection(target, target)
            }
        }

        override fun saveSnapshot(snapshot: IntentSnapshot) {
            if (snapshot.zeroTrace) {
                memorySnapshots.add(0, snapshot)
                while (memorySnapshots.size > 10) memorySnapshots.removeAt(memorySnapshots.lastIndex)
            } else {
                scope.launch { graph.privateData.saveSnapshot(snapshot) }
            }
        }

        override fun snapshots(): List<IntentSnapshot> =
            (memorySnapshots + graph.privateData.current.snapshots).sortedByDescending { it.createdAtMillis }

        override fun deleteSnapshot(id: String) {
            memorySnapshots.removeAll { it.id == id }
            scope.launch { graph.privateData.deleteSnapshot(id) }
        }

        override fun setSessionProfile(id: String?) {
            sessionProfileId = id
            updatePrivacyChrome()
        }

        override fun isCommonWord(word: String, language: String): Boolean? = graph.dictionaries.isCommonWord(word, language)
        override fun commitPendingWord() = input.commitPendingWord()

        override fun textHistory(): Triple<String?, List<ai.intentkey.core.history.TextVersion>, Boolean> {
            val rec = recorder ?: return Triple(null, emptyList(), false)
            val (current, versions) = rec.versions()
            return Triple(current, versions, rec.recording)
        }

        override fun restoreVersion(id: Long): Boolean {
            val rec = recorder ?: return false
            input.commitPendingWord()
            if (rec.restore(id) != HistoryResult.DONE) return false
            input.noteExternalEdit(rec.cursor)
            return true
        }
        override fun noteExternalEdit(newCursor: Int) = input.noteExternalEdit(newCursor)

        override fun copyToClipboard(text: String) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        }

        override fun share(text: String) = shareDiffCard(text)
        override fun actionLabel(action: IntentAction): String = getString(action.labelRes())
        override fun today(): LocalDate = LocalDate.now()
        override fun now(): Long = System.currentTimeMillis()
        override fun locale(): Locale = Locale.forLanguageTag(graph.settings.current.activeLanguage)

        private fun stablePairs(): List<Pair<String, String>> =
            graph.privateData.current.serviceConfig?.translationPairs
                ?.mapNotNull { pair -> if (pair.size == 2) pair[0] to pair[1] else null }
                ?: LanguageCatalog.translationPairs.toList()

        private fun pairs(): List<Pair<String, String>> {
            val preview = if (graph.settings.current.previewLanguages) {
                graph.privateData.current.serviceConfig?.previewPairs?.mapNotNull { if (it.size == 2) it[0] to it[1] else null }
                    ?: LanguageCatalog.previewPairs.toList()
            } else {
                emptyList()
            }
            return (stablePairs() + preview).distinct().filter { allowedLanguage(it.first) && allowedLanguage(it.second) }
        }
    }

    /** Shares the Meaning Diff as text and as an image card. Only the edited text is included. */
    private fun shareDiffCard(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            val dir = File(cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
            val file = File(dir, "meaning-diff-${UUID.randomUUID()}.png")
            file.outputStream().use { renderCard(text).compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(this, "$packageName.share", file)
            intent.type = "image/png"
            intent.putExtra(Intent.EXTRA_STREAM, uri)
            intent.clipData = ClipData.newUri(contentResolver, getString(R.string.app_name), uri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        actions.onClose()
        startActivity(Intent.createChooser(intent, getString(R.string.preview_share_diff)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun renderCard(text: String): Bitmap {
        val width = 1080
        val padding = 64
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = 0xFF14161B.toInt() }
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width - padding * 2)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(10f, 1f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
        val layout = builder.build()
        val bitmap = Bitmap.createBitmap(width, layout.height + padding * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFFFBFBFE.toInt())
        canvas.translate(padding.toFloat(), padding.toFloat())
        layout.draw(canvas)
        return bitmap
    }

    private fun appLabelFor(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun isTalkBackOn(): Boolean =
        getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    /** Measures the keys first and gives panels and the emoji picker the same height (or a readable minimum). */
    private class KeyboardFrame(context: android.content.Context, private val keys: View) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            keys.measure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val panelOpen = (0 until childCount).any { getChildAt(it) !== keys && getChildAt(it).visibility == VISIBLE }
            val minPanel = (MIN_PANEL_DP * resources.displayMetrics.density).toInt()
            val height = if (panelOpen) maxOf(keys.measuredHeight, minPanel) else keys.measuredHeight
            val exact = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child !== keys) child.measure(widthMeasureSpec, exact)
            }
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height)
        }
    }

    companion object {
        private const val DEFAULT_MAX_CHARS = 1500
        /** A copied message counts as "just copied" for this long. */
        private const val REPLY_CLIP_WINDOW_MS = 3 * 60 * 1000L
        private const val REPLY_TOOL_CLIP_WINDOW_MS = 10 * 60 * 1000L
        private const val PRACTICE_REPLY_MESSAGE = "Dai bholi ko meeting ma aaunu huncha?"
        private const val CLIP_HISTORY_MAX_CHARS = 4000
        private const val PRACTICE_DRAFT = "Hi! I can't make it to the meeting tomorrow because I'm not feeling well. Could we move it to [day]? Sorry for the trouble."
        private const val PRACTICE_ANSWER = "This practice box never goes online. In a real chat, IntentKey searches the web and shows a short answer with its sources here."
        private val PRACTICE_REPLIES = listOf("Hajur, aauchu!", "Ma ali dhilo aauna sakchu, huncha?", "Bholi confirm garchu hai.")
        private const val MIN_PANEL_DP = 340
        private const val MAX_KEYBOARD_WIDTH_DP = 640f
        private const val SITUATION_WINDOW = 600
        private const val CONSENT_POLICY_FALLBACK = "2026-10-20"
    }
}
