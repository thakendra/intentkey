package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.policy.AiBlockedReason
import ai.intentkey.core.predict.SuggestionResult
import ai.intentkey.core.situation.SuggestedAction
import ai.intentkey.data.TonePreset
import ai.intentkey.data.TranslationPrefs
import ai.intentkey.ime.Correction
import ai.intentkey.ime.KeyboardPalette

/** One slot in the suggestion strip. */
data class SuggestionSlot(
    val text: String,
    /** The literal typed word; picking it keeps the word and protects it from autocorrect. */
    val keepsTyped: Boolean,
    /** The word that will replace the typed one on space. */
    val isAutocorrect: Boolean,
    /** For shortcuts: the phrase that replaces the trigger word when picked. */
    val expansion: String? = null,
)

data class StripState(
    val slots: List<SuggestionSlot> = emptyList(),
    val correction: Correction? = null,
) {
    companion object {
        fun from(result: SuggestionResult, showSuggestions: Boolean, correction: Correction?, shortcut: SuggestionSlot? = null): StripState {
            val slots = ArrayList<SuggestionSlot>(3)
            shortcut?.let(slots::add)
            if (!showSuggestions) return StripState(slots, correction)
            if (result.autocorrect != null || !result.typedIsValid) slots += SuggestionSlot(result.typed, keepsTyped = true, isAutocorrect = false)
            for (candidate in result.candidates) {
                if (slots.size == 3) break
                if (slots.any { it.text == candidate.text }) continue
                slots += SuggestionSlot(candidate.text, keepsTyped = false, isAutocorrect = candidate.text == result.autocorrect)
            }
            // Keep the autocorrect target in the middle, like other Android keyboards.
            val autocorrectIndex = slots.indexOfFirst { it.isAutocorrect }
            if (autocorrectIndex > 1 && slots.size >= 2) slots.add(1, slots.removeAt(autocorrectIndex))
            return StripState(slots, correction)
        }
    }
}

/** Keyboard chrome the Compose layers render, apart from action state. */
data class ChromeState(
    val palette: KeyboardPalette = KeyboardPalette.light(false),
    val strip: StripState = StripState(),
    val toolbarOpen: Boolean = false,
    val toolbar: List<IntentAction> = IntentAction.defaultOrder,
    val suggested: List<SuggestedAction> = emptyList(),
    val aiBlockedReason: AiBlockedReason? = null,
    val onlineOn: Boolean = false,
    val cloudPaused: Boolean = false,
    val hasConsent: Boolean = false,
    val zeroTrace: Boolean = false,
    /** Zero-Trace forced by the organization or device management; the user cannot turn it off. */
    val zeroTraceLocked: Boolean = false,
    val preferOnDevice: Boolean = false,
    val practiceField: Boolean = false,
    val processorName: String? = null,
    val activeLanguage: String = "en",
    val profileName: String? = null,
    val largeToolbar: Boolean = false,
    val orgName: String? = null,
    val oneHanded: Boolean = false,
    /** The Undo / Redo / History / AI Edit bar above the suggestions (a setting). */
    val editBar: Boolean = true,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** False in password and other sensitive fields, where no history is kept. */
    val historyAvailable: Boolean = false,
    /** A message copied a moment ago, offered for Smart Reply (shortened preview). */
    val replyClip: String? = null,
)

/** Everything the keyboard panels can ask the service to do. */
interface ImeUiCallbacks {
    fun onToggleToolbar()
    fun onOpenImages()
    fun onInsertImage(path: String)
    fun onOpenImageStudio()
    fun onReplyChip()
    fun onDismissReplyChip()
    fun onSmartReplyTool()
    fun onReplyTone(tone: ai.intentkey.core.action.ReplyTone)
    fun onReplyRelationship(relationship: ai.intentkey.core.action.Relationship)
    fun onReplyScript(script: String)
    fun onRetryReply()
    fun onInsertReply(index: Int)
    fun onWriteForMe()
    fun onWriteKind(kind: ai.intentkey.core.action.ComposeKind)
    fun onWriteScript(script: String)
    fun onRetryWrite()
    fun onInsertWrite()
    fun onCopyWriteSubject()
    fun onResearch()
    fun onRetryResearch()
    fun onInsertResearch()
    fun onCopyResearch()
    fun onOpenSource(url: String)
    fun onOpenClipboard()
    fun onInsertClip(text: String)
    fun onPinClip(text: String)
    fun onUnpinClip(id: String)
    fun onForgetClip(id: Long)
    fun onClearClips()
    fun onDictationWrite(text: String)
    fun onAskAi()
    fun onAskMode(mode: ai.intentkey.core.action.AskMode)
    fun onRetryAsk()
    fun onInsertAnswer()
    fun onCopyAnswer()
    fun onRateAnswer(helpful: Boolean) {}
    fun onContinueInApp()
    fun onAddAskTask(index: Int)
    fun onPlanTasks()
    fun onRetryTasks()
    fun onAddPlanned(index: Int)
    fun onAddAllPlanned()
    fun onEditUndo()
    fun onEditRedo()
    fun onOpenHistory()
    fun onAiEdit()
    fun onPreviewVersion(id: Long)
    fun onConfirmRestore()
    fun onCancelRestore()
    fun onAction(action: IntentAction)
    fun onMore()
    fun onSuggestion(slot: SuggestionSlot)
    fun onUndoCorrection()
    fun onCancelLoading()
    fun onUndoInsert()
    fun onOpenRecovery()
    fun onAllowOnline(action: IntentAction)
    fun onPrivacyDetails()
    fun onOpenApp()
    fun onTranslateChanged(prefs: TranslationPrefs, registerId: String?)
    fun onTranslateConfirmed(prefs: TranslationPrefs, registerId: String?)
    fun onSimplifyChanged(level: Int)
    fun onSimplifyConfirmed(level: Int)
    fun onOpenTones()
    fun onToneChosen(preset: TonePreset)
    fun onInsert()
    fun onCopy()
    fun onRetry()
    fun onUseOnline()
    fun onClosePanel()
    fun onUseWholeMessage()
    fun onChangeTranslationSource()
    fun onOpenEditor()
    fun onToggleReceipt()
    fun onKeepPhrase(phrase: String)
    fun onCloserToVoice()
    fun onShareDiff()
    fun onOpenAnchors()
    fun onToggleAnchorToken(index: Int)
    fun onClearAnchors()
    fun onSaveAnchors()
    fun onCheckClarityOnline()
    fun onApplyClarification(index: Int, option: String)
    fun onRestoreSnapshot(id: String)
    fun onDeleteSnapshot(id: String)
    fun onOpenPhrases()
    fun onInsertPhrase(text: String)
    fun onParkDraft()
    fun onDeleteParked(id: String)
    fun onOpenAppStyle()
    fun onAppStyleChanged(profileId: String?, registerId: String?)
    fun onSaveAppStyle()
    fun onToggleZeroTrace()
    fun onTogglePause()
    fun onCycleProfile()
    fun onToggleOneHanded()
    fun onEmoji()
    fun onDictate()
    fun onDictationStop()
    fun onDictationCancel()
    fun onDictationInsert(text: String)
    fun onDictationCleanLocal()
    fun onDictationCleanOnline()
    fun onDictationAllowMic()
    fun onDictationAllowOnline()
}

fun IntentAction.labelRes(): Int = when (this) {
    IntentAction.FIX -> R.string.intent_fix
    IntentAction.CLARIFY -> R.string.intent_clarify
    IntentAction.SHORTEN -> R.string.intent_shorten
    IntentAction.WARMER -> R.string.intent_warmer
    IntentAction.DIRECT -> R.string.intent_direct
    IntentAction.FORMAL -> R.string.intent_formal
    IntentAction.SIMPLIFY -> R.string.intent_simplify
    IntentAction.TRANSLATE -> R.string.intent_translate
    IntentAction.CLARITY -> R.string.intent_clarity
    IntentAction.TONE -> R.string.intent_tone
    IntentAction.CLEANUP -> R.string.intent_cleanup
    IntentAction.TRANSLITERATE -> R.string.intent_transliterate
}

fun IntentAction.descriptionRes(): Int = when (this) {
    IntentAction.FIX -> R.string.intent_fix_desc
    IntentAction.CLARIFY -> R.string.intent_clarify_desc
    IntentAction.SHORTEN -> R.string.intent_shorten_desc
    IntentAction.WARMER -> R.string.intent_warmer_desc
    IntentAction.DIRECT -> R.string.intent_direct_desc
    IntentAction.FORMAL -> R.string.intent_formal_desc
    IntentAction.SIMPLIFY -> R.string.intent_simplify_desc
    IntentAction.TRANSLATE -> R.string.intent_translate_desc
    IntentAction.CLARITY -> R.string.intent_clarity_desc
    IntentAction.TONE -> R.string.intent_tone_desc
    IntentAction.CLEANUP -> R.string.intent_cleanup_desc
    IntentAction.TRANSLITERATE -> R.string.intent_transliterate_desc
}

fun IntentAction.loadingRes(): Int = when (this) {
    IntentAction.FIX -> R.string.loading_fix
    IntentAction.CLARIFY -> R.string.loading_clarify
    IntentAction.SHORTEN -> R.string.loading_shorten
    IntentAction.WARMER -> R.string.loading_warmer
    IntentAction.DIRECT -> R.string.loading_direct
    IntentAction.FORMAL -> R.string.loading_formal
    IntentAction.SIMPLIFY -> R.string.loading_simplify
    IntentAction.TRANSLATE -> R.string.loading_translate
    IntentAction.CLARITY -> R.string.loading_clarity
    IntentAction.TONE -> R.string.loading_tone
    IntentAction.CLEANUP -> R.string.loading_cleanup
    IntentAction.TRANSLITERATE -> R.string.loading_transliterate
}
