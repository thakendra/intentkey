package ai.intentkey.ime

import ai.intentkey.core.action.Confidence
import ai.intentkey.core.action.Formality
import ai.intentkey.core.action.GlossaryItem
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.ProtectedItem
import ai.intentkey.core.action.TransformRequest
import ai.intentkey.core.action.VoiceStrength
import ai.intentkey.core.clarity.AmbiguityRadar
import ai.intentkey.core.clarity.ClarityFinding
import ai.intentkey.core.clarity.FindingCategory
import ai.intentkey.core.lock.LockKind
import ai.intentkey.core.lock.LockReport
import ai.intentkey.core.lock.LockSettings
import ai.intentkey.core.lock.MeaningLockVerifier
import ai.intentkey.core.lock.ProtectedSpanExtractor
import ai.intentkey.core.policy.AiBlockedReason
import ai.intentkey.core.policy.FieldCapabilities
import ai.intentkey.core.register.CulturalRegister
import ai.intentkey.core.shortcuts.Phrase
import ai.intentkey.core.snapshot.IntentSnapshot
import ai.intentkey.core.snapshot.SnapshotLocator
import ai.intentkey.core.text.ContextSnapshot
import ai.intentkey.core.text.DiffMap
import ai.intentkey.core.text.DiffResult
import ai.intentkey.core.text.EditScope
import ai.intentkey.core.text.InsertionRecord
import ai.intentkey.core.text.MeaningDiffCard
import ai.intentkey.core.text.RangeGuard
import ai.intentkey.core.text.Readability
import ai.intentkey.core.text.ReadingLevel
import ai.intentkey.core.text.ScopeFinder
import ai.intentkey.core.text.ScopeMode
import ai.intentkey.core.text.ScopeResult
import ai.intentkey.core.text.ScriptSegmenter
import ai.intentkey.core.text.SentenceChange
import ai.intentkey.core.text.TextWindow
import ai.intentkey.core.text.WordDiff
import ai.intentkey.core.voice.MirrorReport
import ai.intentkey.core.voice.VoiceMirror
import ai.intentkey.core.voice.VoiceProfile
import ai.intentkey.data.ParkedDraft
import ai.intentkey.data.TonePreset
import ai.intentkey.data.TranslationPrefs
import ai.intentkey.net.ActionError
import ai.intentkey.net.TransformOutcome
import ai.intentkey.net.Transformer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** "What was sent?": built from the actual request, shown under every online preview. */
data class DataReceipt(
    val characters: Int,
    val sourceLanguage: String,
    val targetLanguage: String?,
    val voiceSent: Boolean,
    val register: String?,
    val protectedValues: Int,
    val anchors: Int,
    val glossaryTerms: Int,
    val zeroTrace: Boolean,
    val onDevice: Boolean,
    /** Which on-device engine produced the result; null when it ran online. */
    val engine: OnDeviceEngine? = null,
)

/** What can run an action on the phone. */
enum class OnDeviceEngine {
    /** Gemini Nano through Android AICore: used whenever the phone supports the action. */
    GEMINI_NANO,
    /** IntentKey's own rules (spelling, punctuation, dictation tidy-up): only when the user prefers on-device. */
    RULES,
}

/** One word in the anchor editor. */
data class AnchorToken(val start: Int, val end: Int, val text: String, val pinned: Boolean, val autoLocked: Boolean)

/** What the keyboard shows above or instead of the keys for IntentKey actions. */
sealed interface Panel {
    data object None : Panel
    data object MoreActions : Panel
    data class Consent(val action: IntentAction) : Panel
    data class TranslateSetup(
        val prefs: TranslationPrefs,
        val sources: List<String>,
        val targets: List<String>,
        val previewTargets: Set<String>,
        val registers: List<CulturalRegister>,
        val registerId: String?,
    ) : Panel
    data class SimplifySetup(val level: Int) : Panel
    data class Tones(val presets: List<TonePreset>) : Panel
    data class Blocked(val reason: AiBlockedReason) : Panel
    data class AnchorEditor(val scopeStart: Int, val text: String, val tokens: List<AnchorToken>) : Panel
    data class Preview(
        val action: IntentAction,
        val original: String,
        val proposed: String,
        /** Word diff for same-language edits; null for translations. */
        val diff: DiffResult?,
        val diffMap: List<SentenceChange>,
        val lock: LockReport,
        val notes: List<String>,
        val culturalNotes: List<String>,
        val scopeKind: EditScope.Kind,
        val sourceLanguage: String,
        val targetLanguage: String?,
        val sourceUncertain: Boolean,
        val quotaRemaining: Int?,
        val receipt: DataReceipt,
        val mirror: MirrorReport?,
        val profileName: String?,
        val toneName: String?,
        val readingBefore: ReadingLevel?,
        val readingAfter: ReadingLevel?,
        val mixedScript: Boolean,
        val confirmingInsert: Boolean = false,
        val copied: Boolean = false,
        val showReceipt: Boolean = false,
        val keptPhrases: Set<String> = emptySet(),
        internal val snapshot: ContextSnapshot,
        internal val request: TransformRequest,
        internal val mode: ScopeMode,
        internal val translation: TranslationPrefs?,
        internal val tone: TonePreset?,
    ) : Panel
    data class Clarity(
        val scopeStart: Int,
        val text: String,
        val findings: List<ClarityFinding>,
        val canCheckOnline: Boolean,
        val checkingOnline: Boolean = false,
        val checkedOnline: Boolean = false,
        val applied: Int = 0,
        val stale: Boolean = false,
    ) : Panel
    data class Recovery(val snapshots: List<IntentSnapshot>, val notFound: IntentSnapshot? = null, val copied: Boolean = false) : Panel
    /**
     * Smart Reply: three replies to a message the user copied. The message is only sent when the
     * user opens this panel from the Reply chip or tool; nothing is inserted until they tap a reply.
     */
    data class Reply(
        val message: String,
        val tone: ai.intentkey.core.action.ReplyTone = ai.intentkey.core.action.ReplyTone.MIRROR,
        val relationship: ai.intentkey.core.action.Relationship? = null,
        /** "Deva" or "Latn" when the user picked a script; null mirrors the message. */
        val script: String? = null,
        val variants: List<String> = emptyList(),
        val loading: Boolean = true,
        val error: ActionError? = null,
        /** True when there's nothing copied or typed: the panel explains how to use Reply. */
        val needsMessage: Boolean = false,
        /** What the user typed: the reply is written from these words and replaces them on insert. */
        val draft: String = "",
        internal val target: FieldText? = null,
    ) : Panel
    /** Images made in Image Studio (file paths, newest first), to insert into the chat. */
    data class Images(val paths: List<String>) : Panel
    /**
     * Write for me: the instruction the user typed (or dictated) becomes a message, email, leave
     * letter or application. Insert replaces the instruction; dictated instructions insert at the cursor.
     */
    data class Write(
        val instruction: String,
        val kind: ai.intentkey.core.action.ComposeKind = ai.intentkey.core.action.ComposeKind.MESSAGE,
        /** The script the user picked; null follows the instruction. */
        val script: String? = null,
        val subject: String = "",
        val body: String = "",
        val loading: Boolean = true,
        val error: ActionError? = null,
        /** True when there's nothing typed yet: the panel explains how to use it. */
        val needsInstruction: Boolean = false,
        val subjectCopied: Boolean = false,
        internal val target: FieldText? = null,
    ) : Panel
    /** A web answer for the question the user typed, with its sources listed apart from it. */
    data class Research(
        val query: String,
        val answer: String = "",
        val sources: List<ai.intentkey.core.action.ResearchSource> = emptyList(),
        val loading: Boolean = true,
        val error: ActionError? = null,
        val needsQuery: Boolean = false,
        internal val target: FieldText? = null,
    ) : Panel
    /**
     * Ask AI from the keyboard: the typed text (or a message copied a moment ago) with a mode:
     * ask anything, explain, summarize, complete the sentence or weigh pros and cons.
     */
    data class Ask(
        val prompt: String,
        val mode: ai.intentkey.core.action.AskMode = ai.intentkey.core.action.AskMode.CHAT,
        val answer: String = "",
        val tasks: List<ai.intentkey.core.action.PlannedTask> = emptyList(),
        val added: Set<Int> = emptySet(),
        val loading: Boolean = true,
        val error: ActionError? = null,
        val needsPrompt: Boolean = false,
        /** True when the prompt came from the clipboard rather than the field. */
        val fromClipboard: Boolean = false,
        internal val target: FieldText? = null,
        /** 👍 (true) or 👎 (false) once rated. */
        val helpful: Boolean? = null,
    ) : Panel
    /** Daily Life Copilot in the keyboard: tasks found in a message, ready to add to the planner. */
    data class Tasks(
        val source: String,
        val tasks: List<ai.intentkey.core.action.PlannedTask> = emptyList(),
        val added: Set<Int> = emptySet(),
        val summary: String = "",
        val loading: Boolean = true,
        val error: ActionError? = null,
        val needsText: Boolean = false,
    ) : Panel
    /** Clipboard memory: recent copies (memory only, an hour at most) and pinned items. */
    data class Clipboard(
        val recent: List<ClipboardHistory.Clip>,
        val pinned: List<ai.intentkey.data.PinnedClip>,
        /** False when the user turned clipboard memory off in settings. */
        val enabled: Boolean,
    ) : Panel
    /** Text History: earlier versions of this field from this editing session, kept in memory only. */
    data class History(
        /** The field's text now; null when it is too long to read or history is off for this field. */
        val current: String?,
        val versions: List<ai.intentkey.core.history.TextVersion>,
        /** False in password and other sensitive fields, where nothing is recorded. */
        val recording: Boolean,
        /** AI edits kept from earlier sessions (Intent Recovery), offered as a link. */
        val earlierAiEdits: Int,
        val confirming: ai.intentkey.core.history.TextVersion? = null,
        val failed: Boolean = false,
    ) : Panel
    data class Phrases(
        val phrases: List<Phrase>,
        val orgName: String?,
        val orgPhrases: List<Phrase>,
        val parked: List<ParkedDraft>,
    ) : Panel
    data class AppStyle(
        val appLabel: String,
        val key: String,
        val profiles: List<VoiceProfile>,
        val profileId: String?,
        val registers: List<CulturalRegister>,
        val registerId: String?,
    ) : Panel
    data class Dictation(val state: DictationState) : Panel
    data class Failure(
        val action: IntentAction?,
        val error: ActionError,
        val canRetry: Boolean,
        val canOpenEditor: Boolean,
        /** A result the user can still copy, e.g. after a stale replacement was refused. */
        val copyText: String? = null,
        val copied: Boolean = false,
        internal val mode: ScopeMode = ScopeMode.AUTO,
        internal val translation: TranslationPrefs? = null,
        internal val tone: TonePreset? = null,
    ) : Panel
}

/** Text the user typed in the field (the selection, or the paragraph before the cursor) and where it is. */
data class FieldText(val text: String, val start: Int, val end: Int, val original: String)

enum class Notice { TASKS_ADDED, CLIP_INSERTED, IMAGE_INSERTED, IMAGE_COPIED, REPLY_INSERTED, INSERTED, UNDONE, UNDO_FAILED, REDONE, REDO_FAILED, COPIED, RESTORED, PARKED, CLARIFIED, ANCHORS_SAVED, STYLE_SAVED, SHARED }

data class ActionUiState(
    val panel: Panel = Panel.None,
    val loading: IntentAction? = null,
    val inserted: InsertionRecord? = null,
    val notice: Notice? = null,
    /** Anchors pinned for the current text; shown as a count on the toolbar. */
    val anchorCount: Int = 0,
)

/**
 * Runs IntentKey actions from the keyboard: consent at the point of need, scope selection, Intent
 * Anchors and Meaning Lock, Voice Mirror, previews with receipts, replacement that refuses to write
 * over text that changed meanwhile, and recovery of earlier versions.
 */
class ActionController(
    private val scope: CoroutineScope,
    private val environment: Environment,
) {
    interface Environment {
        val editor: Editor?
        val capabilities: FieldCapabilities
        val selection: Pair<Int, Int>
        val activeLanguage: String
        val lockSettings: LockSettings
        /** The Personal Voice profile for this app or field when the user turned voice on, else null. */
        val voiceProfile: VoiceProfile?
        /** Cultural register for this app (Cross-App Style Memory) or null. */
        val sessionRegister: String?
        val glossary: List<GlossaryItem>
        val maxChars: Int
        val hasConsent: Boolean
        /** Consent given, not paused, and allowed by the organization and device management. */
        val onlineAllowed: Boolean
        val zeroTrace: Boolean
        val preferOnDevice: Boolean
        val translation: TranslationPrefs
        val simplifyLevel: Int
        val preserveScripts: Boolean
        val preserveLoanwords: Boolean
        val isPracticeField: Boolean
        val packageName: String
        val appLabel: String
        fun transformer(): Transformer
        /** The on-device engine for this action and language, if any can run it now. */
        fun onDeviceEngine(action: IntentAction, language: String): OnDeviceEngine?
        /** Runs [engine] on the phone; null when it can't produce a result. */
        suspend fun localTransform(engine: OnDeviceEngine, action: IntentAction, text: String, language: String): String?
        fun supportsRewrite(language: String): Boolean
        fun translationSources(): List<String>
        fun translationTargets(source: String): List<String>
        fun previewTargets(source: String): Set<String>
        fun registersFor(language: String): List<CulturalRegister>
        fun saveTranslation(prefs: TranslationPrefs)
        fun saveSimplifyLevel(level: Int)
        fun tonePresets(): List<TonePreset>
        fun profiles(): List<VoiceProfile>
        fun saveAppStyle(key: String, label: String, profileId: String?, registerId: String?)
        fun phrases(): List<Phrase>
        fun orgPhrases(): Pair<String?, List<Phrase>>
        fun parkedDrafts(): List<ParkedDraft>
        fun park(text: String)
        fun deleteParked(id: String)
        fun insertAtCursor(text: String)
        fun saveSnapshot(snapshot: IntentSnapshot)
        fun snapshots(): List<IntentSnapshot>
        fun deleteSnapshot(id: String)
        /** Image Studio results on this phone, newest first. */
        fun imagePaths(): List<String>
        /** Inserts an image into the field; false when the app doesn't take images (it's copied instead). */
        fun insertImage(path: String): Boolean
        /** Smart Reply through the service (or a demo in the practice field). */
        suspend fun reply(request: ai.intentkey.core.action.ReplyRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ReplyResponse>
        suspend fun compose(request: ai.intentkey.core.action.ComposeRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ComposeResponse>
        suspend fun research(request: ai.intentkey.core.action.ResearchRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ResearchResponse>
        /** Clipboard memory: recent copies, pinned items and whether the feature is on. */
        fun clipboard(): Triple<List<ClipboardHistory.Clip>, List<ai.intentkey.data.PinnedClip>, Boolean>
        suspend fun pinClip(text: String)
        suspend fun unpinClip(id: String)
        fun forgetClip(id: Long)
        fun clearClips()
        suspend fun ask(request: ai.intentkey.core.action.AskRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.AskResponse>
        suspend fun plan(request: ai.intentkey.core.action.PlanRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.PlanResponse>
        /** Adds suggested tasks to the planner (with reminders where they have a day and time). */
        suspend fun addTasks(tasks: List<ai.intentkey.core.action.PlannedTask>)
        /** Upcoming planner tasks for the assistant (titles and times only). */
        fun schedule(): List<ai.intentkey.core.action.ScheduleItem>
        /** Sends a 👍/👎 for an AI feature (no text). */
        fun rateAi(feature: String, helpful: Boolean) {}
        /** A message copied a moment ago (not sensitive), offered when the field is empty. */
        fun recentClip(): String?
        /** Opens the app's Assistant with [prompt] to continue there. */
        fun openAssistant(prompt: String)
        /** Inserts text exactly as given (no phrase placeholders). */
        fun insertVerbatim(text: String)
        fun openUrl(url: String)
        /** This field's text now and its earlier versions; recording is false where history is off. */
        fun textHistory(): Triple<String?, List<ai.intentkey.core.history.TextVersion>, Boolean>
        /** Replaces the field with an earlier version; false when that can't be done safely. */
        fun restoreVersion(id: Long): Boolean
        fun setSessionProfile(id: String?)
        fun isCommonWord(word: String, language: String): Boolean?
        fun commitPendingWord()
        fun noteExternalEdit(newCursor: Int)
        fun copyToClipboard(text: String)
        fun share(text: String)
        fun actionLabel(action: IntentAction): String
        fun today(): LocalDate
        fun now(): Long
        fun locale(): Locale
    }

    private val _state = MutableStateFlow(ActionUiState())
    val state: StateFlow<ActionUiState> = _state

    private var job: Job? = null
    private val extractor = ProtectedSpanExtractor { word, language -> environment.isCommonWord(word, language) }

    /** Anchors the user pinned, tied to the exact text they were pinned in. */
    private data class AnchorDraft(val scopeStart: Int, val text: String, val ranges: List<IntRange>)
    private var anchors: AnchorDraft? = null
    /** A Smart Reply waiting for online consent. */
    private var pendingReply: String? = null
    /** Write for me or a web answer waiting for online consent. */
    private var pendingAssist: (() -> Unit)? = null
    private var replyJob: Job? = null

    /** Recovery entry for the insert that Undo can still revert. */
    private var insertedSnapshotId: String? = null
    /** The action the user asked to run online after on-device couldn't, waiting for consent. */
    private var onlineRequested: IntentAction? = null

    // ---- Entry points ---------------------------------------------------------------------------

    fun onActionTapped(action: IntentAction) {
        if (_state.value.loading != null) return
        _state.update { it.copy(inserted = null, notice = null) }
        val capabilities = environment.capabilities
        if (!capabilities.allowAiActions) {
            show(Panel.Blocked(capabilities.aiBlockedReason ?: AiBlockedReason.SPECIALIZED_FIELD))
            return
        }
        // The clarity check runs on the device; it only asks for consent if the user wants the online pass.
        if (action == IntentAction.CLARITY) return startClarity()
        // Nothing leaves the phone on-device, so no online consent is needed.
        val runsLocally = !action.isTranslation && localEngine(action, environment.activeLanguage) != null
        if (!environment.isPracticeField && !runsLocally && !environment.hasConsent) {
            show(Panel.Consent(action))
            return
        }
        when (action) {
            IntentAction.TRANSLATE -> openTranslateSetup(environment.translation, environment.sessionRegister)
            IntentAction.SIMPLIFY -> show(Panel.SimplifySetup(environment.simplifyLevel))
            IntentAction.TONE -> show(Panel.Tones(environment.tonePresets()))
            else -> start(action, ScopeMode.AUTO, null, null)
        }
    }

    fun onMoreTapped() = show(if (_state.value.panel == Panel.MoreActions) Panel.None else Panel.MoreActions)

    fun onConsentGranted(action: IntentAction) {
        show(Panel.None)
        pendingReply?.let { message ->
            pendingReply = null
            return onSmartReply(message)
        }
        pendingAssist?.let { run ->
            pendingAssist = null
            return run()
        }
        if (onlineRequested == action) {
            // The user already chose online for this action; don't try on-device again.
            onlineRequested = null
            return start(action, ScopeMode.AUTO, null, null, forceOnline = true)
        }
        onActionTapped(action)
    }

    fun onTranslateChanged(prefs: TranslationPrefs, registerId: String?) = openTranslateSetup(prefs, registerId)

    fun onTranslateConfirmed(prefs: TranslationPrefs, registerId: String?) {
        environment.saveTranslation(prefs)
        start(IntentAction.TRANSLATE, ScopeMode.AUTO, prefs.copy(), null, registerOverride = registerId)
    }

    fun onSimplifyConfirmed(level: Int) {
        environment.saveSimplifyLevel(level)
        start(IntentAction.SIMPLIFY, ScopeMode.AUTO, null, null, readingLevel = level)
    }

    fun onSimplifyChanged(level: Int) = show(Panel.SimplifySetup(level))

    fun onToneChosen(preset: TonePreset) = start(IntentAction.TONE, ScopeMode.AUTO, null, preset)

    fun onUseWholeMessage() {
        val preview = _state.value.panel as? Panel.Preview ?: return
        start(preview.action, ScopeMode.DRAFT, preview.translation, preview.tone, readingLevel = preview.request.readingLevel)
    }

    fun onChangeTranslationSource() {
        val preview = _state.value.panel as? Panel.Preview ?: return
        openTranslateSetup(preview.translation ?: environment.translation, preview.request.register)
    }

    fun onRetry() {
        when (val panel = _state.value.panel) {
            is Panel.Preview -> start(panel.action, panel.mode, panel.translation, panel.tone, readingLevel = panel.request.readingLevel, registerOverride = panel.request.register)
            is Panel.Failure -> panel.action?.let { start(it, panel.mode, panel.translation, panel.tone) }
            else -> Unit
        }
    }

    /** "Use online" after an on-device action was unavailable: an explicit choice, never automatic. */
    fun onUseOnline() {
        val failure = _state.value.panel as? Panel.Failure ?: return
        val action = failure.action ?: return
        if (!environment.hasConsent) {
            onlineRequested = action
            return show(Panel.Consent(action))
        }
        start(action, failure.mode, failure.translation, failure.tone, forceOnline = true)
    }

    fun onCancelLoading() {
        job?.cancel()
        job = null
        _state.update { it.copy(loading = null) }
    }

    fun onClose() {
        pendingReply = null
        pendingAssist = null
        replyJob?.cancel()
        show(Panel.None)
    }

    fun onCopy() {
        val text = when (val panel = _state.value.panel) {
            is Panel.Preview -> panel.proposed
            is Panel.Failure -> panel.copyText
            is Panel.Recovery -> panel.notFound?.original
            else -> null
        } ?: return
        environment.copyToClipboard(text)
        _state.update { state ->
            when (val panel = state.panel) {
                is Panel.Preview -> state.copy(panel = panel.copy(copied = true))
                is Panel.Failure -> state.copy(panel = panel.copy(copied = true))
                is Panel.Recovery -> state.copy(panel = panel.copy(copied = true))
                else -> state
            }
        }
    }

    fun onToggleReceipt() {
        val preview = _state.value.panel as? Panel.Preview ?: return
        show(preview.copy(showReceipt = !preview.showReceipt))
    }

    // ---- Voice Continuity Mirror ------------------------------------------------------------------

    /** Keeps a drifted phrase: it no longer counts against "sounds like you". */
    fun onKeepPhrase(phrase: String) {
        val preview = _state.value.panel as? Panel.Preview ?: return
        val profile = environment.voiceProfile ?: return
        val kept = preview.keptPhrases + phrase.lowercase()
        show(preview.copy(keptPhrases = kept, mirror = VoiceMirror.compare(profile.traits, preview.proposed, preview.sourceLanguage, kept)))
    }

    /** "Closer to my voice": a new rewrite that avoids the drifted phrases and weighs the profile more. */
    fun onCloserToVoice() {
        val preview = _state.value.panel as? Panel.Preview ?: return
        val drifted = preview.mirror?.drifts?.map { it.phrase }.orEmpty()
        start(
            preview.action, preview.mode, preview.translation, preview.tone,
            readingLevel = preview.request.readingLevel,
            registerOverride = preview.request.register,
            avoid = drifted,
            strongVoice = true,
        )
    }

    fun onShareDiff() {
        val preview = _state.value.panel as? Panel.Preview ?: return
        val card = MeaningDiffCard.text(environment.actionLabel(preview.action), preview.original, preview.proposed, preview.diff, preview.lock)
        environment.share(card)
        _state.update { it.copy(notice = Notice.SHARED) }
    }

    // ---- Insert and undo ------------------------------------------------------------------------

    fun onInsert() {
        val preview = _state.value.panel as? Panel.Preview ?: return
        if (preview.lock.requiresConfirmation && !preview.confirmingInsert) {
            show(preview.copy(confirmingInsert = true))
            return
        }
        val editor = environment.editor
        environment.commitPendingWord()
        val snapshot = preview.snapshot
        val (selectionStart, selectionEnd) = environment.selection
        val current = editor?.let { readRange(it, snapshot.start, snapshot.end, selectionStart, selectionEnd) }
        val unchanged = current == snapshot.original &&
            selectionStart == snapshot.selectionStart && selectionEnd == snapshot.selectionEnd
        if (editor == null || !unchanged) {
            show(staleFailure(preview))
            return
        }
        editor.replaceRange(snapshot.start, snapshot.end, preview.proposed)
        environment.noteExternalEdit(snapshot.start + preview.proposed.length)
        val snapshotId = UUID.randomUUID().toString()
        environment.saveSnapshot(
            IntentSnapshot(
                id = snapshotId,
                createdAtMillis = environment.now(),
                packageName = environment.packageName,
                action = preview.action.wireId,
                original = snapshot.original,
                inserted = preview.proposed,
                anchors = anchors?.takeIf { it.text == snapshot.original }?.ranges?.map { snapshot.original.substring(it.first, it.last + 1) }.orEmpty(),
                voiceProfileId = environment.voiceProfile?.id,
                registerId = preview.request.register,
                zeroTrace = preview.receipt.zeroTrace,
            ),
        )
        anchors = null
        insertedSnapshotId = snapshotId
        _state.value = ActionUiState(
            inserted = InsertionRecord(snapshot.start, preview.proposed, snapshot.original),
            notice = Notice.INSERTED,
        )
    }

    fun onUndoInsert() {
        val record = _state.value.inserted ?: return
        val editor = environment.editor
        val (selectionStart, selectionEnd) = environment.selection
        val end = record.start + record.inserted.length
        val current = editor?.let { readRange(it, record.start, end, selectionStart, selectionEnd) }
        if (editor == null || current != record.inserted) {
            _state.update { it.copy(inserted = null, notice = Notice.UNDO_FAILED) }
            return
        }
        editor.replaceRange(record.start, end, record.replaced)
        environment.noteExternalEdit(record.start + record.replaced.length)
        // The field is back to the earlier version, so its recovery entry would only be a duplicate.
        insertedSnapshotId?.let(environment::deleteSnapshot)
        insertedSnapshotId = null
        _state.update { it.copy(inserted = null, notice = Notice.UNDONE) }
    }

    // ---- My images ---------------------------------------------------------------------------------

    fun onOpenImages() = show(Panel.Images(environment.imagePaths()))

    fun onInsertImage(path: String) {
        val inserted = environment.insertImage(path)
        _state.value = ActionUiState(notice = if (inserted) Notice.IMAGE_INSERTED else Notice.IMAGE_COPIED, anchorCount = _state.value.anchorCount)
    }

    // ---- Smart Reply ------------------------------------------------------------------------------

    /**
     * Reply, from the keyboard: to [message] (copied a moment ago), from the words the user already
     * typed, or both ("no busy" + "Coming tonight?" gives a polite no). With neither, explains how.
     */
    fun onSmartReply(message: String?) {
        if (_state.value.loading != null) return
        _state.update { it.copy(inserted = null, notice = null) }
        val capabilities = environment.capabilities
        if (!capabilities.allowAiActions) return show(Panel.Blocked(capabilities.aiBlockedReason ?: AiBlockedReason.SPECIALIZED_FIELD))
        environment.commitPendingWord()
        val target = fieldText()
        val draft = target?.text.orEmpty()
        val text = message?.trim().orEmpty()
        if (text.isEmpty() && draft.isEmpty()) return show(Panel.Reply(message = "", loading = false, needsMessage = true))
        if (text.length + draft.length > environment.maxChars) {
            return show(Panel.Failure(null, ActionError.TooLong(text.length + draft.length, environment.maxChars), canRetry = false, canOpenEditor = false))
        }
        val panel = Panel.Reply(message = text, draft = draft, target = target)
        if (!environment.isPracticeField && !environment.hasConsent) {
            pendingAssist = { loadReplies(panel) }
            return show(Panel.Consent(IntentAction.CLARIFY))
        }
        loadReplies(panel)
    }

    fun onReplyTone(tone: ai.intentkey.core.action.ReplyTone) {
        val panel = _state.value.panel as? Panel.Reply ?: return
        if (panel.tone != tone) loadReplies(panel.copy(tone = tone))
    }

    fun onReplyRelationship(relationship: ai.intentkey.core.action.Relationship?) {
        val panel = _state.value.panel as? Panel.Reply ?: return
        loadReplies(panel.copy(relationship = if (panel.relationship == relationship) null else relationship))
    }

    fun onReplyScript(script: String?) {
        val panel = _state.value.panel as? Panel.Reply ?: return
        loadReplies(panel.copy(script = if (panel.script == script) null else script))
    }

    fun onRetryReply() {
        val panel = _state.value.panel as? Panel.Reply ?: return
        loadReplies(panel)
    }

    /** Inserts the chosen reply at the cursor; the editing bar's Undo can take it back. */
    fun onInsertReply(index: Int) {
        val panel = _state.value.panel as? Panel.Reply ?: return
        val text = panel.variants.getOrNull(index) ?: return
        replyJob?.cancel()
        // Written from the typed words: the reply takes their place (Undo brings them back).
        if (panel.target != null) return replaceOrInsert(panel.target, text)
        environment.commitPendingWord()
        environment.insertAtCursor(text)
        _state.value = ActionUiState(notice = Notice.REPLY_INSERTED, anchorCount = _state.value.anchorCount)
    }

    private fun loadReplies(panel: Panel.Reply) {
        replyJob?.cancel()
        show(panel.copy(loading = true, error = null, variants = emptyList(), needsMessage = false))
        val request = ai.intentkey.core.action.ReplyRequest(
            message = panel.message,
            draft = panel.draft.ifEmpty { null },
            tone = panel.tone,
            script = panel.script,
            relationship = panel.relationship,
            register = environment.sessionRegister,
        )
        replyJob = scope.launch {
            val outcome = withTimeoutOrNull(TIMEOUT_MS) { environment.reply(request) }
                ?: ai.intentkey.net.AssistOutcome.Failure(ActionError.Timeout)
            val current = _state.value.panel as? Panel.Reply ?: return@launch
            if (current.message != panel.message || current.tone != panel.tone || current.relationship != panel.relationship || current.script != panel.script) return@launch
            show(
                when (outcome) {
                    is ai.intentkey.net.AssistOutcome.Success -> current.copy(loading = false, variants = outcome.value.variants.take(3))
                    is ai.intentkey.net.AssistOutcome.Failure -> current.copy(loading = false, error = outcome.error)
                },
            )
        }
    }

    // ---- Write for me --------------------------------------------------------------------------------

    /** Opens Write for me for [dictated] text, or for what the user typed in the field. */
    fun onWriteForMe(dictated: String? = null) {
        if (_state.value.loading != null) return
        _state.update { it.copy(inserted = null, notice = null) }
        val capabilities = environment.capabilities
        if (!capabilities.allowAiActions) return show(Panel.Blocked(capabilities.aiBlockedReason ?: AiBlockedReason.SPECIALIZED_FIELD))
        environment.commitPendingWord()
        val target = if (dictated == null) fieldText() else null
        val instruction = dictated?.trim() ?: target?.text.orEmpty()
        if (instruction.isEmpty()) return show(Panel.Write(instruction = "", loading = false, needsInstruction = true))
        if (instruction.length > environment.maxChars) {
            return show(Panel.Failure(null, ActionError.TooLong(instruction.length, environment.maxChars), canRetry = false, canOpenEditor = false))
        }
        val panel = Panel.Write(
            instruction = instruction,
            kind = ai.intentkey.core.action.ComposeHints.guessKind(instruction, environment.packageName),
            target = target,
        )
        if (!environment.isPracticeField && !environment.hasConsent) {
            pendingAssist = { loadWrite(panel) }
            return show(Panel.Consent(IntentAction.CLARIFY))
        }
        loadWrite(panel)
    }

    fun onWriteKind(kind: ai.intentkey.core.action.ComposeKind) {
        val panel = _state.value.panel as? Panel.Write ?: return
        if (panel.kind != kind && !panel.needsInstruction) loadWrite(panel.copy(kind = kind))
    }

    fun onWriteScript(script: String) {
        val panel = _state.value.panel as? Panel.Write ?: return
        if (!panel.needsInstruction) loadWrite(panel.copy(script = if (panel.script == script) null else script))
    }

    fun onRetryWrite() {
        val panel = _state.value.panel as? Panel.Write ?: return
        loadWrite(panel)
    }

    fun onCopyWriteSubject() {
        val panel = _state.value.panel as? Panel.Write ?: return
        if (panel.subject.isEmpty()) return
        environment.copyToClipboard(panel.subject)
        show(panel.copy(subjectCopied = true))
    }

    /** Replaces the instruction with the draft (Undo can take it back), or inserts a dictated one at the cursor. */
    fun onInsertWrite() {
        val panel = _state.value.panel as? Panel.Write ?: return
        if (panel.body.isEmpty()) return
        replyJob?.cancel()
        replaceOrInsert(panel.target, panel.body)
    }

    private fun loadWrite(panel: Panel.Write) {
        replyJob?.cancel()
        show(panel.copy(loading = true, error = null, subject = "", body = "", subjectCopied = false))
        val request = ai.intentkey.core.action.ComposeRequest(
            instruction = panel.instruction,
            kind = panel.kind,
            script = panel.script,
            register = environment.sessionRegister,
        )
        replyJob = scope.launch {
            val outcome = withTimeoutOrNull(TIMEOUT_MS) { environment.compose(request) }
                ?: ai.intentkey.net.AssistOutcome.Failure(ActionError.Timeout)
            val current = _state.value.panel as? Panel.Write ?: return@launch
            if (current.instruction != panel.instruction || current.kind != panel.kind || current.script != panel.script) return@launch
            show(
                when (outcome) {
                    is ai.intentkey.net.AssistOutcome.Success -> current.copy(loading = false, subject = outcome.value.subject, body = outcome.value.body)
                    is ai.intentkey.net.AssistOutcome.Failure -> current.copy(loading = false, error = outcome.error)
                },
            )
        }
    }

    // ---- Web answers -----------------------------------------------------------------------------

    /** Answers the question the user typed (or selected) with web search; sources are shown with it. */
    fun onResearch() {
        if (_state.value.loading != null) return
        _state.update { it.copy(inserted = null, notice = null) }
        val capabilities = environment.capabilities
        if (!capabilities.allowAiActions) return show(Panel.Blocked(capabilities.aiBlockedReason ?: AiBlockedReason.SPECIALIZED_FIELD))
        environment.commitPendingWord()
        val target = fieldText()
        val query = target?.text.orEmpty()
        if (query.length < MIN_QUERY) return show(Panel.Research(query = "", loading = false, needsQuery = true))
        if (query.length > MAX_QUERY) {
            return show(Panel.Failure(null, ActionError.TooLong(query.length, MAX_QUERY), canRetry = false, canOpenEditor = false))
        }
        val panel = Panel.Research(query = query, target = target)
        if (!environment.isPracticeField && !environment.hasConsent) {
            pendingAssist = { loadResearch(panel) }
            return show(Panel.Consent(IntentAction.CLARIFY))
        }
        loadResearch(panel)
    }

    fun onRetryResearch() {
        val panel = _state.value.panel as? Panel.Research ?: return
        loadResearch(panel)
    }

    /** Replaces the question with the answer; Undo can take it back. */
    fun onInsertResearch() {
        val panel = _state.value.panel as? Panel.Research ?: return
        if (panel.answer.isEmpty()) return
        replaceOrInsert(panel.target, panel.answer)
    }

    fun onCopyResearch() {
        val panel = _state.value.panel as? Panel.Research ?: return
        if (panel.answer.isEmpty()) return
        val sources = panel.sources.joinToString("\n") { "• ${it.title}: ${it.url}" }
        environment.copyToClipboard(if (sources.isEmpty()) panel.answer else panel.answer + "\n\n" + sources)
        _state.value = ActionUiState(notice = Notice.COPIED, anchorCount = _state.value.anchorCount)
    }

    fun onOpenSource(url: String) {
        if (url.startsWith("https://")) environment.openUrl(url)
    }

    private fun loadResearch(panel: Panel.Research) {
        replyJob?.cancel()
        show(panel.copy(loading = true, error = null, answer = "", sources = emptyList()))
        replyJob = scope.launch {
            val outcome = withTimeoutOrNull(RESEARCH_TIMEOUT_MS) { environment.research(ai.intentkey.core.action.ResearchRequest(panel.query)) }
                ?: ai.intentkey.net.AssistOutcome.Failure(ActionError.Timeout)
            val current = _state.value.panel as? Panel.Research ?: return@launch
            if (current.query != panel.query) return@launch
            show(
                when (outcome) {
                    is ai.intentkey.net.AssistOutcome.Success -> current.copy(loading = false, answer = outcome.value.answer, sources = outcome.value.sources)
                    is ai.intentkey.net.AssistOutcome.Failure -> current.copy(loading = false, error = outcome.error)
                },
            )
        }
    }

    /** Puts [text] in place of [target] when the field still holds it; otherwise at the cursor. */
    private fun replaceOrInsert(target: FieldText?, text: String) {
        val editor = environment.editor
        val (selectionStart, selectionEnd) = environment.selection
        if (target != null && editor != null && readRange(editor, target.start, target.end, selectionStart, selectionEnd) == target.original) {
            editor.replaceRange(target.start, target.end, text)
            environment.noteExternalEdit(target.start + text.length)
            _state.value = ActionUiState(inserted = InsertionRecord(target.start, text, target.original), notice = Notice.INSERTED, anchorCount = _state.value.anchorCount)
        } else {
            environment.insertVerbatim(text)
            _state.value = ActionUiState(notice = Notice.INSERTED, anchorCount = _state.value.anchorCount)
        }
    }

    /** The selection, or the paragraph before the cursor, trimmed; null when there's nothing. */
    private fun fieldText(): FieldText? {
        val editor = environment.editor ?: return null
        val (selectionStart, selectionEnd) = environment.selection
        if (selectionEnd > selectionStart) {
            val selected = editor.selectedText()?.toString() ?: return null
            return selected.trim().takeIf { it.isNotEmpty() }?.let { FieldText(it, selectionStart, selectionEnd, selected) }
        }
        val before = editor.textBeforeCursor(environment.maxChars + 1)?.toString() ?: return null
        val paragraph = before.substringAfterLast('\n')
        val leading = paragraph.length - paragraph.trimStart().length
        val text = paragraph.trim()
        if (text.isEmpty()) return null
        val start = selectionStart - paragraph.length + leading
        return FieldText(text, start, selectionStart, paragraph.substring(leading))
    }

    // ---- Ask AI ------------------------------------------------------------------------------------

    /** Ask AI about the typed text, or about a message copied a moment ago when the field is empty. */
    fun onAskAi() {
        if (_state.value.loading != null) return
        _state.update { it.copy(inserted = null, notice = null) }
        val capabilities = environment.capabilities
        if (!capabilities.allowAiActions) return show(Panel.Blocked(capabilities.aiBlockedReason ?: AiBlockedReason.SPECIALIZED_FIELD))
        environment.commitPendingWord()
        val target = fieldText()
        val clip = if (target == null) environment.recentClip() else null
        val prompt = target?.text ?: clip
        if (prompt.isNullOrBlank()) return show(Panel.Ask(prompt = "", loading = false, needsPrompt = true))
        if (prompt.length > environment.maxChars) {
            return show(Panel.Failure(null, ActionError.TooLong(prompt.length, environment.maxChars), canRetry = false, canOpenEditor = false))
        }
        val panel = Panel.Ask(
            prompt = prompt,
            // A copied message is usually something to understand; typed text is a question or a request.
            mode = if (clip != null) ai.intentkey.core.action.AskMode.EXPLAIN else ai.intentkey.core.action.AskMode.CHAT,
            fromClipboard = clip != null,
            target = target,
        )
        if (!environment.isPracticeField && !environment.hasConsent) {
            pendingAssist = { loadAsk(panel) }
            return show(Panel.Consent(IntentAction.CLARIFY))
        }
        loadAsk(panel)
    }

    fun onAskMode(mode: ai.intentkey.core.action.AskMode) {
        val panel = _state.value.panel as? Panel.Ask ?: return
        if (panel.mode != mode && !panel.needsPrompt) loadAsk(panel.copy(mode = mode))
    }

    fun onRetryAsk() {
        val panel = _state.value.panel as? Panel.Ask ?: return
        loadAsk(panel)
    }

    /**
     * Ask replaces the typed request with the answer; Complete adds the continuation after it; the
     * other modes (and anything about a copied message) insert at the cursor and keep what was typed.
     */
    fun onInsertAnswer() {
        val panel = _state.value.panel as? Panel.Ask ?: return
        if (panel.answer.isEmpty()) return
        replyJob?.cancel()
        when {
            panel.mode == ai.intentkey.core.action.AskMode.CHAT && panel.target != null -> replaceOrInsert(panel.target, panel.answer)
            panel.mode == ai.intentkey.core.action.AskMode.COMPLETE -> {
                val before = environment.editor?.textBeforeCursor(1)?.toString().orEmpty()
                val glue = if (before.isNotEmpty() && !before.last().isWhitespace() && panel.answer.first().isLetterOrDigit()) " " else ""
                environment.insertVerbatim(glue + panel.answer)
                _state.value = ActionUiState(notice = Notice.INSERTED, anchorCount = _state.value.anchorCount)
            }
            else -> {
                environment.insertVerbatim(panel.answer)
                _state.value = ActionUiState(notice = Notice.INSERTED, anchorCount = _state.value.anchorCount)
            }
        }
    }

    fun onCopyAnswer() {
        val panel = _state.value.panel as? Panel.Ask ?: return
        if (panel.answer.isEmpty()) return
        environment.copyToClipboard(panel.answer)
        _state.value = ActionUiState(notice = Notice.COPIED, anchorCount = _state.value.anchorCount)
    }

    /** 👍/👎 on the answer: only the vote and the feature name are sent. */
    fun onRateAnswer(helpful: Boolean) {
        val panel = _state.value.panel as? Panel.Ask ?: return
        if (panel.answer.isEmpty() || panel.helpful == helpful) return
        show(panel.copy(helpful = helpful))
        environment.rateAi("ask", helpful)
    }

    /** Continues the conversation in the app's Assistant, starting from what was asked here. */
    fun onContinueInApp() {
        val panel = _state.value.panel as? Panel.Ask ?: return
        replyJob?.cancel()
        environment.openAssistant(panel.prompt)
        show(Panel.None)
    }

    fun onAddAskTask(index: Int) {
        val panel = _state.value.panel as? Panel.Ask ?: return
        val task = panel.tasks.getOrNull(index) ?: return
        if (index in panel.added) return
        scope.launch {
            environment.addTasks(listOf(task))
            (_state.value.panel as? Panel.Ask)?.let { show(it.copy(added = it.added + index)) }
        }
    }

    private fun loadAsk(panel: Panel.Ask) {
        replyJob?.cancel()
        show(panel.copy(loading = true, error = null, answer = "", tasks = emptyList(), added = emptySet(), helpful = null))
        val request = ai.intentkey.core.action.AskRequest(
            messages = listOf(ai.intentkey.core.action.ChatMessage(ai.intentkey.core.action.ChatMessage.USER, panel.prompt)),
            mode = panel.mode,
            today = environment.today().toString(),
            schedule = environment.schedule(),
        )
        replyJob = scope.launch {
            val outcome = withTimeoutOrNull(RESEARCH_TIMEOUT_MS) { environment.ask(request) }
                ?: ai.intentkey.net.AssistOutcome.Failure(ActionError.Timeout)
            val current = _state.value.panel as? Panel.Ask ?: return@launch
            if (current.prompt != panel.prompt || current.mode != panel.mode) return@launch
            show(
                when (outcome) {
                    is ai.intentkey.net.AssistOutcome.Success -> current.copy(loading = false, answer = outcome.value.answer, tasks = outcome.value.tasks)
                    is ai.intentkey.net.AssistOutcome.Failure -> current.copy(loading = false, error = outcome.error)
                },
            )
        }
    }

    // ---- Tasks (Daily Life Copilot) ------------------------------------------------------------------

    /** Finds tasks in the typed or selected text, or in a message copied a moment ago. */
    fun onPlanTasks() {
        if (_state.value.loading != null) return
        _state.update { it.copy(inserted = null, notice = null) }
        val capabilities = environment.capabilities
        if (!capabilities.allowAiActions) return show(Panel.Blocked(capabilities.aiBlockedReason ?: AiBlockedReason.SPECIALIZED_FIELD))
        environment.commitPendingWord()
        val source = fieldText()?.text ?: environment.recentClip()
        if (source.isNullOrBlank()) return show(Panel.Tasks(source = "", loading = false, needsText = true))
        val panel = Panel.Tasks(source = source.take(MAX_PLAN_CHARS))
        if (!environment.isPracticeField && !environment.hasConsent) {
            pendingAssist = { loadTasks(panel) }
            return show(Panel.Consent(IntentAction.CLARIFY))
        }
        loadTasks(panel)
    }

    fun onRetryTasks() {
        val panel = _state.value.panel as? Panel.Tasks ?: return
        loadTasks(panel)
    }

    fun onAddPlanned(index: Int) {
        val panel = _state.value.panel as? Panel.Tasks ?: return
        val task = panel.tasks.getOrNull(index) ?: return
        if (index in panel.added) return
        scope.launch {
            environment.addTasks(listOf(task))
            (_state.value.panel as? Panel.Tasks)?.let { show(it.copy(added = it.added + index)) }
        }
    }

    fun onAddAllPlanned() {
        val panel = _state.value.panel as? Panel.Tasks ?: return
        val remaining = panel.tasks.filterIndexed { i, _ -> i !in panel.added }
        if (remaining.isEmpty()) return
        scope.launch {
            environment.addTasks(remaining)
            _state.value = ActionUiState(notice = Notice.TASKS_ADDED, anchorCount = _state.value.anchorCount)
        }
    }

    private fun loadTasks(panel: Panel.Tasks) {
        replyJob?.cancel()
        show(panel.copy(loading = true, error = null, tasks = emptyList(), added = emptySet()))
        replyJob = scope.launch {
            val outcome = withTimeoutOrNull(RESEARCH_TIMEOUT_MS) { environment.plan(ai.intentkey.core.action.PlanRequest(panel.source, environment.today().toString())) }
                ?: ai.intentkey.net.AssistOutcome.Failure(ActionError.Timeout)
            val current = _state.value.panel as? Panel.Tasks ?: return@launch
            if (current.source != panel.source) return@launch
            show(
                when (outcome) {
                    is ai.intentkey.net.AssistOutcome.Success -> current.copy(loading = false, tasks = outcome.value.tasks, summary = outcome.value.summary)
                    is ai.intentkey.net.AssistOutcome.Failure -> current.copy(loading = false, error = outcome.error)
                },
            )
        }
    }

    // ---- Clipboard memory ---------------------------------------------------------------------------

    fun onOpenClipboard() {
        _state.update { it.copy(inserted = null, notice = null) }
        refreshClipboard(force = true)
    }

    /** Shows the latest clips; only when the panel is open unless [force]. */
    fun refreshClipboard(force: Boolean = false) {
        if (!force && _state.value.panel !is Panel.Clipboard) return
        val (recent, pinned, enabled) = environment.clipboard()
        show(Panel.Clipboard(recent, pinned, enabled))
    }

    fun onInsertClip(text: String) {
        environment.commitPendingWord()
        environment.insertVerbatim(text)
        _state.value = ActionUiState(notice = Notice.CLIP_INSERTED, anchorCount = _state.value.anchorCount)
    }

    fun onPinClip(text: String) {
        scope.launch {
            environment.pinClip(text)
            refreshClipboard()
        }
    }

    fun onUnpinClip(id: String) {
        scope.launch {
            environment.unpinClip(id)
            refreshClipboard()
        }
    }

    fun onForgetClip(id: Long) {
        environment.forgetClip(id)
        refreshClipboard()
    }

    fun onClearClips() {
        environment.clearClips()
        refreshClipboard()
    }

    // ---- Text History -----------------------------------------------------------------------------

    fun onOpenHistory() {
        environment.commitPendingWord()
        val (current, versions, recording) = environment.textHistory()
        val earlier = environment.snapshots().count { it.packageName == environment.packageName }
        show(Panel.History(current, versions.filter { it.text != current }, recording, earlier))
    }

    /** Shows a version next to the current text before anything is replaced. */
    fun onPreviewVersion(id: Long) {
        val panel = _state.value.panel as? Panel.History ?: return
        show(panel.copy(confirming = panel.versions.firstOrNull { it.id == id }, failed = false))
    }

    fun onCancelRestore() {
        val panel = _state.value.panel as? Panel.History ?: return
        show(panel.copy(confirming = null))
    }

    fun onConfirmRestore() {
        val panel = _state.value.panel as? Panel.History ?: return
        val version = panel.confirming ?: return
        if (environment.restoreVersion(version.id)) {
            anchors = null
            _state.value = ActionUiState(notice = Notice.RESTORED)
        } else {
            show(panel.copy(confirming = null, failed = true))
        }
    }

    /** Feedback for undo and redo from the editing bar. */
    fun showNotice(notice: Notice) {
        _state.update { it.copy(panel = Panel.None, inserted = null, notice = notice) }
    }

    /** The editing bar undid IntentKey's latest insert: same bookkeeping as the notice's Undo. */
    fun onInsertUndoneElsewhere() {
        insertedSnapshotId?.let(environment::deleteSnapshot)
        insertedSnapshotId = null
    }

    // ---- Intent Recovery ------------------------------------------------------------------------

    fun onOpenRecovery() = show(Panel.Recovery(environment.snapshots().filter { it.packageName == environment.packageName }))

    /** Restores the text from before an insertion, with the anchors and voice profile that applied. */
    fun onRestoreSnapshot(id: String) {
        val snapshot = environment.snapshots().firstOrNull { it.id == id } ?: return
        val editor = environment.editor ?: return
        environment.commitPendingWord()
        val (selectionStart, selectionEnd) = environment.selection
        val before = editor.textBeforeCursor(RECOVERY_WINDOW)?.toString() ?: ""
        val selected = if (selectionEnd > selectionStart) editor.selectedText()?.toString().orEmpty() else ""
        val after = editor.textAfterCursor(RECOVERY_WINDOW)?.toString() ?: ""
        val range = SnapshotLocator.locate(before, selected + after, selectionStart, snapshot.inserted)
        if (range == null) {
            show(Panel.Recovery(environment.snapshots().filter { it.packageName == environment.packageName }, notFound = snapshot))
            return
        }
        editor.replaceRange(range.first, range.last + 1, snapshot.original)
        environment.noteExternalEdit(range.first + snapshot.original.length)
        // Restore the intent, not only the text: anchors and the voice profile come back too.
        val restoredAnchors = snapshot.anchors.mapNotNull { anchor ->
            val index = snapshot.original.indexOf(anchor)
            if (index >= 0) index until index + anchor.length else null
        }
        anchors = if (restoredAnchors.isEmpty()) null else AnchorDraft(range.first, snapshot.original, restoredAnchors)
        snapshot.voiceProfileId?.let(environment::setSessionProfile)
        environment.deleteSnapshot(snapshot.id)
        _state.value = ActionUiState(notice = Notice.RESTORED, anchorCount = restoredAnchors.size)
    }

    fun onDeleteSnapshot(id: String) {
        environment.deleteSnapshot(id)
        onOpenRecovery()
    }

    // ---- Intent Anchors -------------------------------------------------------------------------

    fun onOpenAnchors() {
        environment.commitPendingWord()
        val window = environment.editor?.let(::readWindow)
        val scopeFound = when (val result = window?.let { ScopeFinder.find(it, ScopeMode.AUTO, environment.maxChars, environment.locale()) } ?: ScopeResult.Unreadable) {
            is ScopeResult.Found -> result.scope
            ScopeResult.Empty -> return show(Panel.Failure(null, ActionError.NothingToEdit, canRetry = false, canOpenEditor = false))
            ScopeResult.Unreadable -> return show(Panel.Failure(null, ActionError.NoContext, canRetry = false, canOpenEditor = true))
            is ScopeResult.TooLong -> return show(Panel.Failure(null, ActionError.TooLong(result.length, result.max), canRetry = false, canOpenEditor = true))
        }
        val existing = anchors?.takeIf { it.text == scopeFound.text }?.ranges.orEmpty()
        val auto = extractor.extract(scopeFound.text, environment.activeLanguage, environment.lockSettings)
        val tokens = Regex("""[\p{L}\p{M}\p{N}'’@#$%€£/.:_-]+""").findAll(scopeFound.text).map { m ->
            val range = m.range
            val clean = m.value.trimEnd('.', ':', ',')
            AnchorToken(
                start = range.first,
                end = range.first + clean.length,
                text = clean,
                pinned = existing.any { it.first <= range.first && range.first <= it.last },
                autoLocked = auto.any { it.start < range.first + clean.length && range.first < it.end },
            )
        }.filter { it.text.isNotEmpty() }.toList()
        show(Panel.AnchorEditor(scopeFound.start, scopeFound.text, tokens))
    }

    fun onToggleAnchorToken(index: Int) {
        val editor = _state.value.panel as? Panel.AnchorEditor ?: return
        show(editor.copy(tokens = editor.tokens.mapIndexed { i, token -> if (i == index) token.copy(pinned = !token.pinned) else token }))
    }

    fun onClearAnchors() {
        val editor = _state.value.panel as? Panel.AnchorEditor ?: return
        show(editor.copy(tokens = editor.tokens.map { it.copy(pinned = false) }))
    }

    /** Saves pinned words; neighbouring pinned words become one anchor phrase. */
    fun onSaveAnchors() {
        val editor = _state.value.panel as? Panel.AnchorEditor ?: return
        val ranges = ArrayList<IntRange>()
        var current: IntRange? = null
        editor.tokens.forEachIndexed { i, token ->
            if (!token.pinned) {
                current?.let(ranges::add)
                current = null
                return@forEachIndexed
            }
            val previous = editor.tokens.getOrNull(i - 1)
            val adjacent = previous?.pinned == true && editor.text.substring(previous.end, token.start).isBlank()
            current = if (adjacent && current != null) current!!.first until token.end else {
                current?.let(ranges::add)
                token.start until token.end
            }
        }
        current?.let(ranges::add)
        anchors = if (ranges.isEmpty()) null else AnchorDraft(editor.scopeStart, editor.text, ranges)
        _state.value = ActionUiState(notice = Notice.ANCHORS_SAVED, anchorCount = ranges.size)
    }

    // ---- Ambiguity Radar ------------------------------------------------------------------------

    private fun startClarity() {
        environment.commitPendingWord()
        val window = environment.editor?.let(::readWindow)
        // Misreadings are judged on the whole message, as the situation chip that suggests this check is.
        val scopeFound = when (val result = window?.let { ScopeFinder.find(it, ScopeMode.DRAFT, environment.maxChars, environment.locale()) } ?: ScopeResult.Unreadable) {
            is ScopeResult.Found -> result.scope
            ScopeResult.Empty -> return show(Panel.Failure(IntentAction.CLARITY, ActionError.NothingToEdit, canRetry = false, canOpenEditor = false))
            ScopeResult.Unreadable -> return show(Panel.Failure(IntentAction.CLARITY, ActionError.NoContext, canRetry = false, canOpenEditor = true))
            is ScopeResult.TooLong -> return show(Panel.Failure(IntentAction.CLARITY, ActionError.TooLong(result.length, result.max), canRetry = false, canOpenEditor = true))
        }
        val findings = AmbiguityRadar.scan(scopeFound.text, environment.activeLanguage, environment.today())
        val canOnline = !environment.isPracticeField && environment.supportsRewrite(environment.activeLanguage)
        show(Panel.Clarity(scopeFound.start, scopeFound.text, findings, canCheckOnline = canOnline))
    }

    /** The optional online pass: the service flags subtler risks. Still never edits. */
    fun onCheckClarityOnline() {
        val panel = _state.value.panel as? Panel.Clarity ?: return
        if (!environment.hasConsent) return show(Panel.Consent(IntentAction.CLARITY))
        show(panel.copy(checkingOnline = true))
        val transformer = environment.transformer()
        job?.cancel()
        job = scope.launch {
            val request = TransformRequest(IntentAction.CLARITY, panel.text, environment.activeLanguage)
            val outcome = withTimeoutOrNull(TIMEOUT_MS) { transformer.transform(request) } ?: TransformOutcome.Failure(ActionError.Timeout)
            val latest = _state.value.panel as? Panel.Clarity ?: return@launch
            when (outcome) {
                is TransformOutcome.Failure -> show(Panel.Failure(IntentAction.CLARITY, outcome.error, canRetry = false, canOpenEditor = false))
                is TransformOutcome.Success -> {
                    val extra = outcome.response.findings.mapNotNull { finding ->
                        val index = latest.text.indexOf(finding.text).takeIf { it >= 0 && finding.text.isNotEmpty() } ?: return@mapNotNull null
                        val end = index + finding.text.length
                        if (latest.findings.any { it.start < end && index < it.end }) return@mapNotNull null
                        ClarityFinding(index, end, finding.text, FindingCategory.OTHER, listOfNotNull(finding.suggestion?.takeIf { it.isNotBlank() }), finding.reason)
                    }
                    show(latest.copy(findings = (latest.findings + extra).sortedBy { it.start }, checkingOnline = false, checkedOnline = true))
                }
            }
        }
    }

    /** Applies one clarification the user chose, after checking the text is still there. */
    fun onApplyClarification(findingIndex: Int, option: String) {
        val panel = _state.value.panel as? Panel.Clarity ?: return
        val finding = panel.findings.getOrNull(findingIndex) ?: return
        val editor = environment.editor ?: return
        environment.commitPendingWord()
        val start = panel.scopeStart + finding.start
        val end = panel.scopeStart + finding.end
        val (selectionStart, selectionEnd) = environment.selection
        if (readRange(editor, start, end, selectionStart, selectionEnd) != finding.text) {
            show(panel.copy(stale = true))
            return
        }
        editor.replaceRange(start, end, option)
        environment.noteExternalEdit(start + option.length)
        val delta = option.length - finding.text.length
        val text = panel.text.substring(0, finding.start) + option + panel.text.substring(finding.end)
        val remaining = panel.findings.filterIndexed { i, _ -> i != findingIndex }.map {
            if (it.start >= finding.end) it.copy(start = it.start + delta, end = it.end + delta) else it
        }
        show(panel.copy(text = text, findings = remaining, applied = panel.applied + 1))
    }

    // ---- Phrases, parked drafts, app style --------------------------------------------------------

    fun onOpenPhrases() {
        val (orgName, orgPhrases) = environment.orgPhrases()
        show(Panel.Phrases(environment.phrases(), orgName, orgPhrases, environment.parkedDrafts()))
    }

    fun onInsertPhrase(text: String) {
        show(Panel.None)
        environment.insertAtCursor(text)
    }

    fun onParkDraft() {
        environment.commitPendingWord()
        val window = environment.editor?.let(::readWindow) ?: return show(Panel.Failure(null, ActionError.NoContext, canRetry = false, canOpenEditor = true))
        when (val result = ScopeFinder.find(window, ScopeMode.DRAFT, PARK_MAX, environment.locale())) {
            is ScopeResult.Found -> {
                environment.park(result.scope.text)
                _state.value = ActionUiState(notice = Notice.PARKED)
            }
            ScopeResult.Empty -> show(Panel.Failure(null, ActionError.NothingToEdit, canRetry = false, canOpenEditor = false))
            else -> show(Panel.Failure(null, ActionError.TooLong(PARK_MAX + 1, PARK_MAX), canRetry = false, canOpenEditor = true))
        }
    }

    fun onDeleteParked(id: String) {
        environment.deleteParked(id)
        onOpenPhrases()
    }

    fun onOpenAppStyle(currentProfileId: String?) {
        val key = "app:" + environment.packageName
        show(
            Panel.AppStyle(
                appLabel = environment.appLabel,
                key = key,
                profiles = environment.profiles(),
                profileId = currentProfileId,
                registers = environment.registersFor(environment.activeLanguage),
                registerId = environment.sessionRegister,
            ),
        )
    }

    fun onAppStyleChanged(profileId: String?, registerId: String?) {
        val panel = _state.value.panel as? Panel.AppStyle ?: return
        show(panel.copy(profileId = profileId, registerId = registerId))
    }

    fun onSaveAppStyle() {
        val panel = _state.value.panel as? Panel.AppStyle ?: return
        environment.saveAppStyle(panel.key, panel.appLabel, panel.profileId, panel.registerId)
        environment.setSessionProfile(panel.profileId)
        _state.value = ActionUiState(notice = Notice.STYLE_SAVED, anchorCount = _state.value.anchorCount)
    }

    /** Shows a failure for work started outside this controller (e.g. online speech clean-up). */
    fun onActionTappedFailure(action: IntentAction, error: ActionError) =
        show(Panel.Failure(action, error, canRetry = false, canOpenEditor = false))

    fun showDictation(state: DictationState?) {
        if (state == null) {
            if (_state.value.panel is Panel.Dictation) show(Panel.None)
        } else {
            show(Panel.Dictation(state))
        }
    }

    /** Typing or moving the cursor dismisses the undo offer and notices. */
    fun onUserActivity() {
        val state = _state.value
        if (state.inserted != null || state.notice != null) _state.update { it.copy(inserted = null, notice = null) }
    }

    fun onFinishInput() {
        job?.cancel()
        job = null
        anchors = null
        _state.value = ActionUiState()
    }

    // ---- Core flow --------------------------------------------------------------------------------

    private fun openTranslateSetup(prefs: TranslationPrefs, registerId: String?) {
        val sources = environment.translationSources()
        val source = prefs.source.takeIf { it == AUTO || it in sources } ?: AUTO
        val targets = environment.translationTargets(source)
        val target = prefs.target.takeIf { it in targets } ?: targets.firstOrNull { it != environment.activeLanguage } ?: targets.firstOrNull()
        val registers = target?.let(environment::registersFor).orEmpty()
        show(
            Panel.TranslateSetup(
                prefs = prefs.copy(source = source, target = target ?: prefs.target),
                sources = sources,
                targets = targets,
                previewTargets = environment.previewTargets(source),
                registers = registers,
                registerId = registerId?.takeIf { id -> registers.any { it.id == id } },
            ),
        )
    }

    private fun start(
        action: IntentAction,
        mode: ScopeMode,
        translation: TranslationPrefs?,
        tone: TonePreset?,
        readingLevel: Int? = null,
        registerOverride: String? = null,
        avoid: List<String> = emptyList(),
        strongVoice: Boolean = false,
        forceOnline: Boolean = false,
    ) {
        environment.commitPendingWord()
        val editor = environment.editor
        val window = editor?.let(::readWindow)
        val result = window?.let { ScopeFinder.find(it, mode, environment.maxChars, environment.locale()) } ?: ScopeResult.Unreadable
        val scopeFound = when (result) {
            is ScopeResult.Found -> result.scope
            ScopeResult.Empty -> return show(Panel.Failure(action, ActionError.NothingToEdit, canRetry = false, canOpenEditor = false))
            ScopeResult.Unreadable -> return show(Panel.Failure(action, ActionError.NoContext, canRetry = false, canOpenEditor = true))
            is ScopeResult.TooLong -> return show(
                Panel.Failure(action, ActionError.TooLong(result.length, result.max), canRetry = false, canOpenEditor = true),
            )
        }

        val source = if (action.isTranslation) translation?.source ?: AUTO else environment.activeLanguage
        val target = if (action.isTranslation) translation?.target else null
        val lockLanguage = if (source == AUTO) environment.activeLanguage else source

        // On-device first: Gemini Nano whenever the phone can, IntentKey's rules when the user prefers
        // on-device. If it can't produce a result, the user chooses whether to go online; never silently.
        val engine = if (forceOnline || action.isTranslation || environment.isPracticeField) null else localEngine(action, lockLanguage)
        if (engine != null) {
            val spans = extractor.extract(scopeFound.text, lockLanguage, environment.lockSettings, userAnchorsFor(scopeFound))
            val request = TransformRequest(action, scopeFound.text, lockLanguage)
            val (selectionStart, selectionEnd) = environment.selection
            val snapshot = ContextSnapshot(scopeFound.start, scopeFound.end, scopeFound.text, selectionStart, selectionEnd)
            job?.cancel()
            _state.update { it.copy(panel = Panel.None, loading = action, inserted = null, notice = null) }
            job = scope.launch {
                val output = withTimeoutOrNull(TIMEOUT_MS) { environment.localTransform(engine, action, scopeFound.text, lockLanguage) }
                _state.update { it.copy(loading = null) }
                if (output == null) {
                    show(Panel.Failure(action, ActionError.OnDeviceUnavailable, canRetry = false, canOpenEditor = false, mode = mode, translation = translation, tone = tone))
                    return@launch
                }
                show(
                    buildPreview(
                        action, scopeFound, mode, translation, tone, request, spans, output,
                        ai.intentkey.core.action.TransformResponse(text = output), lockLanguage, null, sourceUncertain = false,
                        snapshot, onDevice = engine,
                    ),
                )
            }
            return
        }
        if (!forceOnline && environment.preferOnDevice && !environment.isPracticeField) {
            return show(Panel.Failure(action, ActionError.OnDeviceUnavailable, canRetry = false, canOpenEditor = false, mode = mode, translation = translation, tone = tone))
        }

        if (!action.isTranslation && !environment.supportsRewrite(source)) {
            return show(Panel.Failure(action, ActionError.UnsupportedRewrite(source), canRetry = false, canOpenEditor = false))
        }
        if (action.isTranslation && (target == null || (source != AUTO && target !in environment.translationTargets(source)))) {
            return show(
                Panel.Failure(
                    action,
                    ActionError.UnsupportedPair(source, target ?: "", environment.translationTargets(source)),
                    canRetry = false,
                    canOpenEditor = false,
                ),
            )
        }

        // Anchors: the user's pins, plus segments already in the target language when translating mixed text.
        val userAnchors = userAnchorsFor(scopeFound).toMutableList()
        val mixed = ScriptSegmenter.isMixed(scopeFound.text)
        if (action.isTranslation && target != null && mixed && environment.preserveLoanwords) {
            userAnchors += ScriptSegmenter.lockedForTranslation(scopeFound.text, target, environment.preserveScripts)
                .filter { range -> userAnchors.none { it.first < range.last + 1 && range.first < it.last + 1 } }
        }
        val spans = extractor.extract(scopeFound.text, lockLanguage, environment.lockSettings, userAnchors)
        val profile = environment.voiceProfile
        val voiceTraits = when {
            action == IntentAction.TONE -> tone?.traits
            action.isTranslation || action == IntentAction.FIX || action == IntentAction.CLEANUP -> null
            else -> profile?.traits?.takeIf { !it.isNeutral || strongVoice }
        }
        val register = registerOverride ?: tone?.register ?: environment.sessionRegister
            ?.takeIf { id -> environment.registersFor(target ?: lockLanguage).any { it.id == id } }
        val request = TransformRequest(
            action = action,
            text = scopeFound.text,
            sourceLanguage = source,
            targetLanguage = target,
            formality = translation?.formality ?: Formality.DEFAULT,
            voice = voiceTraits,
            protectedItems = spans.map { ProtectedItem(it.text, it.kind) },
            register = register,
            readingLevel = if (action == IntentAction.SIMPLIFY) readingLevel ?: environment.simplifyLevel else null,
            glossary = environment.glossary,
            avoidPhrases = avoid,
            voiceStrength = if (strongVoice) VoiceStrength.STRONG else VoiceStrength.NORMAL,
            preserveScripts = environment.preserveScripts && mixed,
            toneName = tone?.name,
        )
        val (selectionStart, selectionEnd) = environment.selection
        val snapshot = ContextSnapshot(scopeFound.start, scopeFound.end, scopeFound.text, selectionStart, selectionEnd)
        val transformer = environment.transformer()

        job?.cancel()
        _state.update { it.copy(panel = Panel.None, loading = action, inserted = null, notice = null) }
        job = scope.launch {
            val outcome = withTimeoutOrNull(TIMEOUT_MS) { transformer.transform(request) }
                ?: TransformOutcome.Failure(ActionError.Timeout)
            _state.update { it.copy(loading = null) }
            when (outcome) {
                is TransformOutcome.Failure -> show(
                    Panel.Failure(
                        action = action,
                        error = outcome.error,
                        canRetry = outcome.error.isRetryable(),
                        canOpenEditor = outcome.error is ActionError.TooLong,
                        mode = mode,
                        translation = translation,
                        tone = tone,
                    ),
                )
                is TransformOutcome.Success -> {
                    val response = outcome.response
                    val detected = response.detectedSourceLanguage?.takeIf { it.isNotBlank() }
                    val effectiveSource = if (source == AUTO) detected ?: lockLanguage else source
                    show(
                        buildPreview(
                            action, scopeFound, mode, translation, tone, request, spans, response.text, response,
                            effectiveSource, target, source == AUTO && response.sourceConfidence == Confidence.LOW, snapshot,
                            onDevice = null,
                        ),
                    )
                }
            }
        }
    }

    private fun buildPreview(
        action: IntentAction,
        scopeFound: EditScope,
        mode: ScopeMode,
        translation: TranslationPrefs?,
        tone: TonePreset?,
        request: TransformRequest,
        spans: List<ai.intentkey.core.lock.ProtectedSpan>,
        proposed: String,
        response: ai.intentkey.core.action.TransformResponse,
        sourceLanguage: String,
        target: String?,
        sourceUncertain: Boolean,
        snapshot: ContextSnapshot,
        onDevice: OnDeviceEngine?,
    ): Panel.Preview {
        val outputLanguage = target ?: sourceLanguage
        val lock = MeaningLockVerifier.verify(
            original = scopeFound.text,
            output = proposed,
            spans = spans,
            sourceLanguage = sourceLanguage,
            outputLanguage = outputLanguage,
            settings = environment.lockSettings,
            renderings = response.anchorRenderings.associate { it.anchor to it.rendering },
        )
        // A script change (transliteration) changes every word but not the meaning, so like a
        // translation it shows the two versions side by side instead of a word diff.
        val diff = if (action.isTranslation || action == IntentAction.TRANSLITERATE) null else WordDiff.diff(scopeFound.text, proposed)
        val profile = environment.voiceProfile
        val mirror = if (profile != null && !action.isTranslation && action != IntentAction.FIX && action != IntentAction.CLEANUP && action != IntentAction.TONE) {
            VoiceMirror.compare(profile.traits, proposed, sourceLanguage)
        } else {
            null
        }
        return Panel.Preview(
            action = action,
            original = scopeFound.text,
            proposed = proposed,
            diff = diff,
            diffMap = diff?.let { DiffMap.of(scopeFound.text, it) }.orEmpty(),
            lock = lock,
            notes = response.notes,
            culturalNotes = response.culturalNotes,
            scopeKind = scopeFound.kind,
            sourceLanguage = sourceLanguage,
            targetLanguage = target,
            sourceUncertain = sourceUncertain,
            quotaRemaining = response.quota?.remaining,
            receipt = DataReceipt(
                characters = request.text.length,
                sourceLanguage = request.sourceLanguage,
                targetLanguage = request.targetLanguage,
                voiceSent = request.voice != null,
                register = request.register,
                protectedValues = request.protectedItems.count { it.kind != LockKind.ANCHOR },
                anchors = request.protectedItems.count { it.kind == LockKind.ANCHOR },
                glossaryTerms = request.glossary.size,
                zeroTrace = onDevice == null && environment.zeroTrace,
                onDevice = onDevice != null,
                engine = onDevice,
            ),
            mirror = mirror,
            profileName = profile?.name?.takeIf { mirror != null },
            toneName = tone?.name,
            readingBefore = if (action == IntentAction.SIMPLIFY) Readability.measure(scopeFound.text, sourceLanguage) else null,
            readingAfter = if (action == IntentAction.SIMPLIFY) Readability.measure(proposed, sourceLanguage) else null,
            mixedScript = ScriptSegmenter.isMixed(scopeFound.text),
            snapshot = snapshot,
            request = request,
            mode = mode,
            translation = translation,
            tone = tone,
        )
    }

    /** Gemini Nano runs whenever it can; IntentKey's rules only when the user prefers on-device. */
    private fun localEngine(action: IntentAction, language: String): OnDeviceEngine? =
        when (val engine = environment.onDeviceEngine(action, language)) {
            OnDeviceEngine.GEMINI_NANO -> engine
            OnDeviceEngine.RULES -> engine.takeIf { environment.preferOnDevice }
            null -> null
        }

    private fun userAnchorsFor(scopeFound: EditScope): List<IntRange> =
        anchors?.takeIf { it.text == scopeFound.text && it.scopeStart == scopeFound.start }?.ranges.orEmpty()

    private fun readWindow(editor: Editor): TextWindow? {
        val (selectionStart, selectionEnd) = environment.selection
        if (selectionStart < 0) return null
        val before = editor.textBeforeCursor(WINDOW)?.toString() ?: return null
        val selected = if (selectionEnd > selectionStart) editor.selectedText()?.toString() ?: return null else ""
        val after = editor.textAfterCursor(WINDOW)?.toString().orEmpty()
        return TextWindow(
            before = before,
            selected = selected,
            after = after,
            selectionStart = selectionStart,
            beforeTruncated = before.length >= WINDOW,
            afterTruncated = after.length >= WINDOW,
        )
    }

    private fun readRange(editor: Editor, start: Int, end: Int, selectionStart: Int, selectionEnd: Int): String? {
        val plan = RangeGuard.plan(start, end, selectionStart, selectionEnd) ?: return null
        return RangeGuard.read(
            plan, start, end, selectionStart, selectionEnd,
            before = editor.textBeforeCursor(plan.beforeChars),
            selected = if (selectionEnd > selectionStart) editor.selectedText() else "",
            after = editor.textAfterCursor(plan.afterChars),
        )
    }

    private fun staleFailure(preview: Panel.Preview) = Panel.Failure(
        action = preview.action,
        error = ActionError.Stale,
        canRetry = false,
        canOpenEditor = false,
        copyText = preview.proposed,
    )

    private fun show(panel: Panel) = _state.update { it.copy(panel = panel, anchorCount = anchorCountFor()) }

    private fun anchorCountFor(): Int = anchors?.ranges?.size ?: 0

    private fun ActionError.isRetryable() = this is ActionError.Offline || this is ActionError.Timeout || this is ActionError.Service

    companion object {
        const val AUTO = "auto"
        private const val WINDOW = 2000
        private const val RECOVERY_WINDOW = 4000
        private const val PARK_MAX = 10_000
        private const val TIMEOUT_MS = 25_000L
        /** Web search takes longer than a text edit. */
        private const val RESEARCH_TIMEOUT_MS = 60_000L
        private const val MIN_QUERY = 3
        private const val MAX_PLAN_CHARS = 4000
        private const val MAX_QUERY = 300
    }
}
