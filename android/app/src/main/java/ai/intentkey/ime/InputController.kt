package ai.intentkey.ime

import ai.intentkey.core.policy.FieldCapabilities
import ai.intentkey.core.policy.FieldPolicy
import ai.intentkey.core.policy.KeyboardMode
import ai.intentkey.core.predict.SuggestionResult
import ai.intentkey.core.text.Graphemes
import java.util.Locale

enum class ShiftState { OFF, ONCE, LOCKED }

/** An autocorrection that can be undone with the next delete or from the suggestion strip. */
data class Correction(val original: String, val corrected: String, val separator: String)

/** Typing preferences the controller needs, read on every keystroke. */
data class TypingPrefs(
    val suggestions: Boolean = true,
    val autocorrect: Boolean = true,
    val autoCapitalize: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    /** French typography: a narrow no-break space before ? ! ; : */
    val frenchSpacing: Boolean = true,
    /**
     * Transliteration typing (romanized Nepali → Devanagari): the top candidate replaces the word
     * on space whether or not autocorrect is on; backspace right after restores what was typed.
     */
    val transliterate: Boolean = false,
    /** What "." types for languages with their own full stop: the danda "।" or the Urdu "۔"; null keeps ".". */
    val fullStop: String? = null,
)

/**
 * Turns key presses into editor operations: composing the current word, autocorrect with undo,
 * smart spacing, auto-capitalization and grapheme-safe deletion.
 *
 * Cursor model: after each of its own edits the controller updates an optimistic cursor and queues
 * the position it expects the host to report. A selection update matching a queued position is an
 * echo of IntentKey's own edit (possibly late); anything else means the host or the user moved the
 * cursor, and word state is dropped instead of guessed.
 */
class InputController(
    private val prefs: () -> TypingPrefs,
    private val listener: Listener,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Listener {
        fun onShiftChanged(state: ShiftState)
        /** The word at the cursor or the correction state changed; suggestions should refresh. */
        fun onContextChanged()
        /** The user kept a word autocorrect wanted to change; protect it if the field allows learning. */
        fun onWordKept(word: String)
        /** A key press or cursor move that should dismiss transient UI such as "Inserted · Undo". */
        fun onUserActivity()
        /** The host or the user moved the cursor or changed the text outside IntentKey's own edits. */
        fun onHostChanged() = Unit
    }

    var editor: Editor? = null
    var capabilities: FieldCapabilities = FieldPolicy.evaluate(FieldPolicy.TYPE_CLASS_TEXT, 0)
        private set
    var locale: Locale = Locale.ENGLISH
    /** Suggestion results from the background engine, used for autocorrect when they match. */
    var latestSuggestions: SuggestionResult? = null
    /** Synchronous fallback when the background result is not ready yet. */
    var suggest: ((String) -> SuggestionResult?)? = null

    private var imeAction = 0
    private var noEnterAction = false
    private var rawKeyEvents = false

    private val composing = StringBuilder()
    private var composingStart = -1
    private var wordStartedWithAutoShift = false

    var shift = ShiftState.OFF
        private set
    private var shiftIsAuto = false
    private var lastShiftTap = 0L

    var lastCorrection: Correction? = null
        private set
    private var phantomSpace = false
    private var lastSpaceAt = 0L

    /** Selection as last reported by the host, or as predicted after IntentKey's own edits. */
    var selectionStart = -1
        private set
    var selectionEnd = -1
        private set
    private val expected = ArrayDeque<Int>()
    private val keptThisSession = HashSet<String>()

    val composingText: String get() = composing.toString()

    fun startInput(
        capabilities: FieldCapabilities,
        rawKeyEvents: Boolean,
        imeAction: Int,
        noEnterAction: Boolean,
        initialSelectionStart: Int,
        initialSelectionEnd: Int,
    ) {
        this.capabilities = capabilities
        this.imeAction = imeAction
        this.noEnterAction = noEnterAction
        this.rawKeyEvents = rawKeyEvents
        resetWordState()
        latestSuggestions = null
        selectionStart = initialSelectionStart
        selectionEnd = initialSelectionEnd
        expected.clear()
        if (shift != ShiftState.LOCKED) setShift(ShiftState.OFF, auto = false)
        updateAutoShift()
        listener.onContextChanged()
    }

    fun finishInput() {
        if (composing.isNotEmpty()) editor?.finishComposingText()
        resetWordState()
    }

    private val usesComposing: Boolean
        get() = !rawKeyEvents && capabilities.allowSuggestions && prefs().let { it.suggestions || it.autocorrect || it.transliterate }

    // ---- Keys ---------------------------------------------------------------------------------

    fun onText(raw: String) {
        val editor = editor ?: return
        listener.onUserActivity()
        lastCorrection = null
        val text = applyShift(raw).let { if (it == ".") prefs().fullStop ?: it else it }
        if (usesComposing && isWordText(text, extendingWord = composing.isNotEmpty())) {
            if (composing.isEmpty()) {
                composingStart = if (hasSelection) selectionStart else cursor()
                wordStartedWithAutoShift = shift == ShiftState.ONCE && shiftIsAuto
            }
            phantomSpace = false
            composing.append(text)
            editor.setComposingText(composing)
            expect(composingStart + composing.length)
        } else {
            commitComposing(autocorrect = text in AUTOCORRECT_SEPARATORS, separator = text)
            if (phantomSpace && text in SPACE_SWALLOWING_PUNCTUATION && editor.textBeforeCursor(1)?.toString() == " ") {
                editor.deleteBeforeCursor(1)
                expect(cursor() - 1)
            }
            val addSpaceAfter = phantomSpace && text in SPACE_AFTER_PUNCTUATION
            phantomSpace = false
            val before = if (text in FRENCH_SPACED && prefs().frenchSpacing && locale.language == "fr") editor.textBeforeCursor(1)?.toString() else null
            val spaced = if (!before.isNullOrEmpty() && !before[0].isWhitespace()) NARROW_NBSP + text else text
            commit(if (addSpaceAfter) "$spaced " else spaced)
            phantomSpace = addSpaceAfter
        }
        if (shift == ShiftState.ONCE) setShift(ShiftState.OFF, auto = false)
        updateAutoShift()
        listener.onContextChanged()
    }

    fun onSpace() {
        val editor = editor ?: return
        listener.onUserActivity()
        val now = clock()
        if (composing.isNotEmpty()) {
            commitComposing(autocorrect = true, separator = " ")
            commit(" ")
            lastSpaceAt = now
        } else {
            lastCorrection = null
            val doubleSpace = prefs().doubleSpacePeriod && capabilities.mode == KeyboardMode.TEXT &&
                now - lastSpaceAt < DOUBLE_SPACE_WINDOW_MS
            val before = if (doubleSpace) editor.textBeforeCursor(2)?.toString() else null
            when {
                before != null && before.length == 2 && before[1] == ' ' && (isWordChar(before[0].code) || before[0] in "\"')") -> {
                    editor.beginBatchEdit()
                    editor.deleteBeforeCursor(1)
                    editor.commitText((prefs().fullStop ?: ".") + " ")
                    editor.endBatchEdit()
                    expect(cursor() + 1)
                    lastSpaceAt = 0L
                }
                phantomSpace -> lastSpaceAt = now // A space was already added after the picked word.
                else -> {
                    commit(" ")
                    lastSpaceAt = now
                }
            }
            phantomSpace = false
        }
        if (shift == ShiftState.ONCE && !shiftIsAuto) setShift(ShiftState.OFF, auto = false)
        updateAutoShift()
        listener.onContextChanged()
    }

    fun onEnter() {
        val editor = editor ?: return
        listener.onUserActivity()
        commitComposing(autocorrect = true, separator = "\n")
        lastCorrection = null
        phantomSpace = false
        val sendsAction = !capabilities.multiLine && !noEnterAction &&
            imeAction != EDITOR_ACTION_NONE && imeAction != EDITOR_ACTION_UNSPECIFIED
        if (sendsAction) {
            editor.performEditorAction(imeAction)
        } else {
            editor.sendNewline()
            expectUnknown()
        }
        updateAutoShift()
        listener.onContextChanged()
    }

    fun onDelete() {
        val editor = editor ?: return
        listener.onUserActivity()
        if (lastCorrection != null && revertCorrection(keepSeparator = false)) return
        lastCorrection = null
        phantomSpace = false
        when {
            composing.isNotEmpty() -> {
                val start = composingStart
                val shorter = Graphemes.dropLast(composing)
                composing.setLength(0)
                composing.append(shorter)
                if (composing.isEmpty()) {
                    editor.commitText("")
                    composingStart = -1
                } else {
                    editor.setComposingText(composing)
                }
                expect(start + composing.length)
            }
            hasSelection -> {
                editor.commitText("")
                expect(selectionStart)
            }
            rawKeyEvents -> {
                editor.sendDeleteKey()
                expectUnknown()
            }
            else -> {
                val before = editor.textBeforeCursor(MAX_GRAPHEME_READ)
                if (before.isNullOrEmpty()) {
                    editor.sendDeleteKey() // Lets apps handle delete at the start of a field (e.g. chips).
                    expectUnknown()
                } else {
                    val length = Graphemes.lastClusterLength(before)
                    editor.deleteBeforeCursor(length)
                    expect(cursor() - length)
                }
            }
        }
        updateAutoShift()
        listener.onContextChanged()
    }

    fun onShiftTap() {
        val now = clock()
        listener.onUserActivity()
        when (shift) {
            ShiftState.OFF -> setShift(ShiftState.ONCE, auto = false)
            ShiftState.ONCE ->
                if (!shiftIsAuto && now - lastShiftTap < DOUBLE_TAP_MS) setShift(ShiftState.LOCKED, auto = false)
                else setShift(ShiftState.OFF, auto = false)
            ShiftState.LOCKED -> setShift(ShiftState.OFF, auto = false)
        }
        lastShiftTap = now
    }

    fun onShiftLongPress() = setShift(ShiftState.LOCKED, auto = false)

    /** Commits a suggestion in place of the current word, followed by a space. */
    fun onSuggestion(word: String, keptAsTyped: Boolean) {
        val editor = editor ?: return
        listener.onUserActivity()
        lastCorrection = null
        if (composing.isNotEmpty()) {
            editor.commitText(word)
            expect(composingStart + word.length)
            composing.setLength(0)
            composingStart = -1
        } else {
            val current = wordBeforeCursor()
            editor.beginBatchEdit()
            if (current.isNotEmpty()) editor.deleteBeforeCursor(current.length)
            editor.commitText(word)
            editor.endBatchEdit()
            expect(cursor() - current.length + word.length)
        }
        if (keptAsTyped) keep(word)
        if (editor.textAfterCursor(1)?.toString()?.startsWith(" ") != true) {
            commit(" ")
            phantomSpace = true
        }
        if (shift == ShiftState.ONCE) setShift(ShiftState.OFF, auto = false)
        updateAutoShift()
        listener.onContextChanged()
    }

    /** Restores the word before the last autocorrection (from the strip's undo chip). */
    fun onUndoCorrection() {
        listener.onUserActivity()
        revertCorrection(keepSeparator = true)
    }

    /** Inserts text as typed, outside word composition (emoji, clipboard-free inserts). */
    fun insertVerbatim(text: String) {
        val editor = editor ?: return
        listener.onUserActivity()
        commitPendingWord()
        lastCorrection = null
        phantomSpace = false
        editor.commitText(text)
        expect((if (hasSelection) selectionStart else cursor()) + text.length)
        updateAutoShift()
        listener.onContextChanged()
    }

    /** Commits the word being composed as typed, without autocorrect (before actions and emoji). */
    fun commitPendingWord() {
        val editor = editor ?: return
        if (composing.isEmpty()) return
        editor.finishComposingText()
        resetWordState()
        listener.onContextChanged()
    }

    /** Records an edit made by another component (an inserted preview) so its echo is recognized. */
    fun noteExternalEdit(newCursor: Int) {
        resetWordState()
        expect(newCursor)
        listener.onContextChanged()
    }

    fun onSelectionUpdate(newStart: Int, newEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        val echo = newStart == newEnd && consumeExpected(newStart)
        val composingIntact = composing.isNotEmpty() && candidatesStart >= 0 && candidatesEnd == newStart && newStart == newEnd
        if (!echo || expected.isEmpty()) {
            // Keep the optimistic position while newer echoes are still pending.
            selectionStart = newStart
            selectionEnd = newEnd
        }
        if (!echo && !composingIntact) {
            // The host or the user moved the cursor or changed the text: drop word state.
            if (composing.isNotEmpty()) editor?.finishComposingText()
            resetWordState()
            expected.clear()
            listener.onHostChanged()
            listener.onUserActivity()
        }
        updateAutoShift()
        listener.onContextChanged()
    }

    /** The word at the cursor that suggestions should be shown for. */
    fun wordForSuggestions(): String {
        if (composing.isNotEmpty()) return composing.toString()
        if (hasSelection) return ""
        val after = editor?.textAfterCursor(1)?.toString().orEmpty()
        if (after.isNotEmpty() && isWordChar(after.codePointAt(0))) return ""
        return wordBeforeCursor()
    }

    // ---- Internals ----------------------------------------------------------------------------

    private val hasSelection: Boolean get() = selectionEnd > selectionStart

    private fun cursor(): Int = expected.lastOrNull()?.takeIf { it != UNKNOWN } ?: selectionStart.coerceAtLeast(0)

    private fun resetWordState() {
        composing.setLength(0)
        composingStart = -1
        lastCorrection = null
        phantomSpace = false
    }

    private fun commitComposing(autocorrect: Boolean, separator: String) {
        val editor = editor ?: return
        if (composing.isEmpty()) return
        val typed = composing.toString()
        var finalWord = typed
        if (autocorrect && shouldAutocorrect(typed)) {
            val result = latestSuggestions?.takeIf { it.typed == typed } ?: suggest?.invoke(typed)
            val correction = result?.autocorrect
            if (correction != null && correction != typed) {
                finalWord = correction
                lastCorrection = Correction(typed, correction, separator)
            }
        }
        editor.commitText(finalWord)
        expect(composingStart + finalWord.length)
        composing.setLength(0)
        composingStart = -1
    }

    private fun shouldAutocorrect(typed: String): Boolean {
        // Transliteration is how the language is written, not a correction: it doesn't depend on the
        // autocorrect setting or capitals, only on fields that allow suggestions and on kept words.
        if (prefs().transliterate) return capabilities.allowSuggestions && typed.lowercase(locale) !in keptThisSession
        if (!capabilities.allowAutocorrect || !prefs().autocorrect) return false
        if (typed.lowercase(locale) in keptThisSession) return false
        // A capital the user typed mid-sentence usually starts a name: leave it alone.
        if (typed.first().isUpperCase() && !wordStartedWithAutoShift) return false
        return true
    }

    private fun revertCorrection(keepSeparator: Boolean): Boolean {
        val editor = editor ?: return false
        val correction = lastCorrection ?: return false
        lastCorrection = null
        val current = correction.corrected + correction.separator
        if (editor.textBeforeCursor(current.length)?.toString() != current) return false
        val restored = correction.original + if (keepSeparator) correction.separator else ""
        editor.beginBatchEdit()
        editor.deleteBeforeCursor(current.length)
        editor.commitText(restored)
        editor.endBatchEdit()
        expect(cursor() - current.length + restored.length)
        keep(correction.original)
        updateAutoShift()
        listener.onContextChanged()
        return true
    }

    private fun keep(word: String) {
        keptThisSession += word.lowercase(locale)
        if (capabilities.allowLearning) listener.onWordKept(word)
    }

    private fun commit(text: String) {
        val editor = editor ?: return
        val start = if (hasSelection) selectionStart else cursor()
        editor.commitText(text)
        expect(start + text.length)
    }

    private fun applyShift(text: String): String {
        if (shift == ShiftState.OFF || text == "ß") return text
        val single = text.codePointCount(0, text.length) == 1
        return if (single && Character.isLetter(text.codePointAt(0))) text.uppercase(locale) else text
    }

    /** Re-evaluates auto-capitals after typing preferences change (for example a language switch). */
    fun refreshShift() = updateAutoShift()

    private fun updateAutoShift() {
        if (shift == ShiftState.LOCKED) return
        val wantsCapital = prefs().autoCapitalize && capabilities.allowAutoCapitalize && composing.isEmpty() &&
            (editor?.capitalizeAtCursor() ?: false)
        when {
            wantsCapital && shift == ShiftState.OFF -> setShift(ShiftState.ONCE, auto = true)
            !wantsCapital && shift == ShiftState.ONCE && shiftIsAuto -> setShift(ShiftState.OFF, auto = false)
        }
    }

    private fun setShift(state: ShiftState, auto: Boolean) {
        val changed = state != shift
        shift = state
        shiftIsAuto = auto && state == ShiftState.ONCE
        if (changed) listener.onShiftChanged(state)
    }

    private fun wordBeforeCursor(): String {
        val before = editor?.textBeforeCursor(MAX_WORD_READ)?.toString() ?: return ""
        var index = before.length
        while (index > 0) {
            val codePoint = before.codePointBefore(index)
            val apostrophe = codePoint == '\''.code || codePoint == '’'.code
            if (!isWordChar(codePoint) && !(apostrophe && index < before.length)) break
            index -= Character.charCount(codePoint)
        }
        return before.substring(index).trimStart('\'', '’')
    }

    private fun isWordText(text: String, extendingWord: Boolean): Boolean {
        if (text.isEmpty()) return false
        if ((text == "'" || text == "’") && extendingWord) return true
        return text.codePoints().allMatch(::isWordChar)
    }

    private fun isWordChar(codePoint: Int): Boolean {
        if (Character.isLetterOrDigit(codePoint)) return true
        val type = Character.getType(codePoint)
        return type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun expect(position: Int) {
        val clamped = position.coerceAtLeast(0)
        if (expected.size >= MAX_EXPECTED) expected.removeFirst()
        expected.addLast(clamped)
        selectionStart = clamped
        selectionEnd = clamped
    }

    private fun expectUnknown() {
        expected.clear()
        expected.addLast(UNKNOWN)
    }

    private fun consumeExpected(position: Int): Boolean {
        if (expected.isEmpty()) return false
        if (expected.first() == UNKNOWN) {
            expected.clear()
            return true
        }
        val index = expected.indexOf(position)
        if (index < 0) return false
        repeat(index + 1) { expected.removeFirst() }
        return true
    }

    companion object {
        const val EDITOR_ACTION_UNSPECIFIED = 0
        const val EDITOR_ACTION_NONE = 1
        private const val UNKNOWN = Int.MIN_VALUE
        private const val MAX_EXPECTED = 32
        private const val MAX_GRAPHEME_READ = 32
        private const val MAX_WORD_READ = 48
        private const val DOUBLE_TAP_MS = 400L
        private const val DOUBLE_SPACE_WINDOW_MS = 450L
        private const val DANDA = "।"
        private const val URDU_STOP = "۔"
        private val AUTOCORRECT_SEPARATORS = setOf(".", ",", "!", "?", ";", ":", DANDA, URDU_STOP, "؟", "،")
        private val SPACE_SWALLOWING_PUNCTUATION = setOf(".", ",", "!", "?", ";", ":", ")", "…", DANDA, URDU_STOP, "؟", "،")
        private val SPACE_AFTER_PUNCTUATION = setOf(".", ",", "!", "?", ";", ":", "…", DANDA, URDU_STOP, "؟", "،")
        private val FRENCH_SPACED = setOf("?", "!", ";", ":")
        private const val NARROW_NBSP = "\u202F"
    }
}
