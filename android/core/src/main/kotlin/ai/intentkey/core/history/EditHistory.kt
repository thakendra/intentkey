package ai.intentkey.core.history

/** What kind of change an undo step reverses; also the label shown for it. */
enum class EditKind {
    /** Letters, spaces and punctuation typed on the keys. */
    TYPING,
    /** Backspace or a deleted selection. */
    DELETE,
    /** Autocorrect or a picked suggestion replacing the word being typed. */
    CORRECTION,
    /** Emoji, phrases, dictation and other multi-character inserts. */
    INSERT,
    /** AI rewrites, clarifications and other whole-range replacements. */
    REPLACE,
}

/**
 * One reversible change: at [start], [removed] was replaced by [inserted]. Offsets are in the
 * field's text as it was just before the change.
 */
data class TextEdit(
    val start: Int,
    val removed: String,
    val inserted: String,
    val kind: EditKind,
    val atMillis: Long,
) {
    val isNoOp: Boolean get() = removed == inserted

    /** The change that undoes this one. */
    fun inverse(): TextEdit = TextEdit(start, inserted, removed, kind, atMillis)
}

/** Why a version was kept; shown as its label in Text History. */
enum class VersionReason { ORIGINAL, PAUSE, BEFORE_REPLACE, AFTER_REPLACE, BEFORE_DELETE, BEFORE_RESTORE }

data class TextVersion(val id: Long, val text: String, val atMillis: Long, val reason: VersionReason)

/**
 * Undo/redo history for one editing session, plus whole-text versions for Text History.
 *
 * Grouping follows familiar keyboards: one undo step per typed word (with the space after it),
 * autocorrections as their own step, consecutive backspaces merged, and anything else (inserts,
 * AI rewrites) as single steps. A pause longer than [mergeWindowMs] always starts a new step.
 *
 * The history stores what changed, not whether it is still true: callers verify the field still
 * contains the expected text before applying an undo or redo.
 */
class EditHistory(
    private val maxSteps: Int = 200,
    private val maxVersions: Int = 30,
    private val mergeWindowMs: Long = 1500,
) {
    private val undo = ArrayDeque<TextEdit>()
    private val redo = ArrayDeque<TextEdit>()
    private val _versions = ArrayDeque<TextVersion>()
    private var sealed = false
    private var nextVersionId = 1L

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()
    fun peekUndo(): TextEdit? = undo.lastOrNull()
    fun peekRedo(): TextEdit? = redo.lastOrNull()
    val lastEditAt: Long? get() = undo.lastOrNull()?.atMillis

    /** Newest first. */
    val versions: List<TextVersion> get() = _versions.reversed()

    /** Records a change made by the keyboard. Any new change clears the redo history. */
    fun record(edit: TextEdit) {
        if (edit.isNoOp) return
        redo.clear()
        val last = undo.lastOrNull()
        if (last != null && !sealed && canMerge(last, edit)) {
            undo.removeLast()
            val merged = merge(last, edit)
            if (!merged.isNoOp) undo.addLast(merged)
        } else {
            undo.addLast(edit)
            while (undo.size > maxSteps) undo.removeFirst()
        }
        sealed = false
    }

    /** The next recorded change starts a new step (used after undo, redo and cursor jumps). */
    fun seal() {
        sealed = true
    }

    /** Moves the newest step to the redo history once the caller has reverted it in the field. */
    fun commitUndo(): TextEdit? = undo.removeLastOrNull()?.also { redo.addLast(it); sealed = true }

    /** Moves the newest undone step back once the caller has reapplied it in the field. */
    fun commitRedo(): TextEdit? = redo.removeLastOrNull()?.also { undo.addLast(it); sealed = true }

    /** Drops the newest undo step, e.g. when the field no longer contains it. */
    fun dropUndo() {
        undo.removeLastOrNull()
    }

    fun dropRedo() {
        redo.removeLastOrNull()
    }

    /** Keeps [text] as a version unless it equals the newest one. */
    fun addVersion(text: String, atMillis: Long, reason: VersionReason) {
        if (_versions.lastOrNull()?.text == text) return
        _versions.addLast(TextVersion(nextVersionId++, text, atMillis, reason))
        while (_versions.size > maxVersions) _versions.removeFirst()
    }

    fun version(id: Long): TextVersion? = _versions.firstOrNull { it.id == id }

    fun clear() {
        undo.clear()
        redo.clear()
        _versions.clear()
        sealed = false
    }

    private fun canMerge(last: TextEdit, edit: TextEdit): Boolean {
        if (edit.atMillis - last.atMillis > mergeWindowMs) return false
        // Consecutive backspaces before the previous deletion.
        if (last.kind == EditKind.DELETE && edit.kind == EditKind.DELETE && last.inserted.isEmpty() && edit.inserted.isEmpty()) {
            return edit.start + edit.removed.length == last.start
        }
        if (last.kind != EditKind.TYPING && last.kind != EditKind.CORRECTION) return false
        if (edit.kind != EditKind.TYPING && edit.kind != EditKind.DELETE) return false
        // The new change must only touch text the previous step put there (or append right after it).
        val lastEnd = last.start + last.inserted.length
        if (edit.start < last.start || edit.start + edit.removed.length > lastEnd) return false
        val appending = edit.start == lastEnd && edit.removed.isEmpty()
        // After a correction, only the separator that triggered it joins the step.
        if (last.kind == EditKind.CORRECTION) return appending && edit.inserted.none { it.isLetterOrDigit() }
        val endsWord = last.inserted.lastOrNull()?.let { !it.isLetterOrDigit() } == true
        // Backspace inside the word being typed is part of typing; after a finished word it is its own step.
        if (edit.kind == EditKind.DELETE) return !endsWord
        // A new word after a space or punctuation is a new step.
        val startsWord = edit.inserted.firstOrNull()?.isLetterOrDigit() == true
        return !(appending && endsWord && startsWord)
    }

    private fun merge(last: TextEdit, edit: TextEdit): TextEdit {
        if (last.kind == EditKind.DELETE && edit.kind == EditKind.DELETE && last.inserted.isEmpty() && edit.inserted.isEmpty()) {
            return last.copy(start = edit.start, removed = edit.removed + last.removed, atMillis = edit.atMillis)
        }
        val offset = edit.start - last.start
        val inserted = last.inserted.replaceRange(offset, offset + edit.removed.length, edit.inserted)
        return last.copy(inserted = inserted, atMillis = edit.atMillis)
    }
}
