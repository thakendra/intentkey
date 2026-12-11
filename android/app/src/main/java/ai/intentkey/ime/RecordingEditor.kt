package ai.intentkey.ime

import ai.intentkey.core.history.EditHistory
import ai.intentkey.core.history.EditKind
import ai.intentkey.core.history.TextEdit
import ai.intentkey.core.history.TextVersion
import ai.intentkey.core.history.VersionReason

/** What happened when the user asked to undo, redo or restore. */
enum class HistoryResult { DONE, NOTHING, BLOCKED }

/**
 * Wraps the host editor and records every change the keyboard makes, for Undo, Redo and Text
 * History. Android has no system-wide undo for keyboards, so only IntentKey's own edits are
 * recorded, and each undo first checks that the field still contains what IntentKey put there:
 * if the app or another input method changed it, the action is refused instead of guessed.
 *
 * Positions are absolute offsets. The recorder follows the selection and composing region through
 * its own edits; after anything it can't model (key events, changes made by the app) it re-reads
 * the cursor from the field before recording again. History lives in memory only.
 */
class RecordingEditor(
    private val inner: Editor,
    private val history: EditHistory,
    private val clock: () -> Long,
    private val onChanged: () -> Unit,
) : Editor by inner {

    /** Off for passwords and other sensitive fields: nothing is recorded there. */
    var recording = true
        private set

    private var selStart = -1
    private var selEnd = -1
    private var compStart = -1
    private var compText = ""
    private var known = false

    /** The cursor after IntentKey's last change, for the input controller's echo tracking. */
    val cursor: Int get() = selEnd

    fun startSession(record: Boolean, selectionStart: Int, selectionEnd: Int) {
        recording = record
        selStart = selectionStart
        selEnd = selectionEnd
        compStart = -1
        compText = ""
        known = selectionStart >= 0
        history.seal()
    }

    /** The app or the user moved the cursor or changed the text: positions must be re-read. */
    fun hostChanged() {
        known = false
        compStart = -1
        compText = ""
        history.seal()
    }

    // ---- Recorded edits ---------------------------------------------------------------------------

    override fun setComposingText(text: CharSequence): Boolean {
        val value = text.toString()
        val (start, removed) = currentTarget() ?: return passThrough { inner.setComposingText(text) }
        checkpointBefore(EditKind.TYPING, removed)
        val done = inner.setComposingText(text)
        compStart = start
        compText = value
        moveTo(start + value.length)
        record(start, removed, value, EditKind.TYPING)
        return done
    }

    override fun commitText(text: CharSequence): Boolean {
        val value = text.toString()
        val composing = compStart >= 0
        val (start, removed) = currentTarget() ?: return passThrough { inner.commitText(text) }
        val kind = when {
            value.isEmpty() -> EditKind.DELETE
            composing && value.startsWith(removed) -> EditKind.TYPING
            composing -> EditKind.CORRECTION
            removed.isEmpty() && value.length <= 2 -> EditKind.TYPING
            else -> EditKind.INSERT
        }
        checkpointBefore(kind, removed)
        val done = inner.commitText(text)
        compStart = -1
        compText = ""
        moveTo(start + value.length)
        record(start, removed, value, kind)
        return done
    }

    override fun finishComposingText(): Boolean {
        compStart = -1
        compText = ""
        return inner.finishComposingText()
    }

    override fun deleteBeforeCursor(length: Int): Boolean {
        if (!ready()) return passThrough { inner.deleteBeforeCursor(length) }
        val removed = inner.textBeforeCursor(length)?.toString().orEmpty()
        val start = selStart - removed.length
        checkpointBefore(EditKind.DELETE, removed)
        val done = inner.deleteBeforeCursor(length)
        selStart -= removed.length
        selEnd -= removed.length
        record(start, removed, "", EditKind.DELETE)
        return done
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        val done = inner.setSelection(start, end)
        selStart = start
        selEnd = end
        history.seal()
        return done
    }

    override fun sendNewline() {
        val target = currentTarget()
        inner.sendNewline()
        if (target == null) return
        // A newline key event replaces the selection like typed text in standard editors.
        compStart = -1
        compText = ""
        moveTo(target.first + 1)
        record(target.first, target.second, "\n", EditKind.TYPING)
    }

    override fun sendDeleteKey() {
        inner.sendDeleteKey()
        hostChanged() // The app decides what a delete key removes; re-read before recording again.
    }

    override fun performEditorAction(actionId: Int): Boolean {
        val done = inner.performEditorAction(actionId)
        hostChanged() // Sending often clears the field.
        return done
    }

    /** AI rewrites, clarifications and restores: one undo step, with versions before and after. */
    override fun replaceRange(start: Int, end: Int, text: CharSequence) {
        val value = text.toString()
        val removed = if (recording && ready()) readRange(start, end) else null
        if (removed != null) readAll()?.let { history.addVersion(it, clock(), VersionReason.BEFORE_REPLACE) }
        inner.replaceRange(start, end, text)
        compStart = -1
        compText = ""
        if (removed == null) {
            hostChanged()
            return
        }
        selStart = start + value.length
        selEnd = selStart
        record(start, removed, value, EditKind.REPLACE)
        readAll()?.let { history.addVersion(it, clock(), VersionReason.AFTER_REPLACE) }
        onChanged()
    }

    // ---- Undo, redo, restore ----------------------------------------------------------------------

    val canUndo: Boolean get() = recording && history.canUndo
    val canRedo: Boolean get() = recording && history.canRedo
    val newestStepKind: EditKind? get() = history.peekUndo()?.kind

    fun undo(): HistoryResult {
        val edit = history.peekUndo() ?: return HistoryResult.NOTHING
        if (!ready() || readRange(edit.start, edit.start + edit.inserted.length) != edit.inserted) return blocked()
        val end = edit.start + edit.removed.length
        apply(edit.start, edit.inserted.length, edit.removed, end to end)
        history.commitUndo()
        onChanged()
        return HistoryResult.DONE
    }

    fun redo(): HistoryResult {
        val edit = history.peekRedo() ?: return HistoryResult.NOTHING
        if (!ready() || readRange(edit.start, edit.start + edit.removed.length) != edit.removed) return blocked()
        val end = edit.start + edit.inserted.length
        apply(edit.start, edit.removed.length, edit.inserted, end to end)
        history.commitRedo()
        onChanged()
        return HistoryResult.DONE
    }

    /** The field's text now (null when it is too long or unreadable) and earlier versions, newest first. */
    fun versions(): Pair<String?, List<TextVersion>> {
        if (!recording) return null to emptyList()
        return readAll() to history.versions
    }

    /** Replaces the whole field with an earlier version, as one undoable step. */
    fun restore(versionId: Long): HistoryResult {
        val version = history.version(versionId) ?: return HistoryResult.NOTHING
        if (!ready()) return HistoryResult.BLOCKED
        val current = readAll() ?: return HistoryResult.BLOCKED
        if (current == version.text) return HistoryResult.NOTHING
        history.addVersion(current, clock(), VersionReason.BEFORE_RESTORE)
        replaceRange(0, current.length, version.text)
        return HistoryResult.DONE
    }

    fun clear() {
        history.clear()
        onChanged()
    }

    // ---- Internals --------------------------------------------------------------------------------

    private fun blocked(): HistoryResult {
        // Older steps were recorded against text that is no longer there; keep versions, drop steps.
        while (history.canUndo) history.dropUndo()
        while (history.canRedo) history.dropRedo()
        onChanged()
        return HistoryResult.BLOCKED
    }

    private fun apply(start: Int, length: Int, text: String, cursor: Pair<Int, Int>) {
        inner.beginBatchEdit()
        inner.finishComposingText()
        inner.setSelection(start, start + length)
        inner.commitText(text)
        if (cursor.first != start + text.length || cursor.second != cursor.first) inner.setSelection(cursor.first, cursor.second)
        inner.endBatchEdit()
        compStart = -1
        compText = ""
        selStart = cursor.first
        selEnd = cursor.second
    }

    /** Where the next commit or composing update lands, and the text it replaces. */
    private fun currentTarget(): Pair<Int, String>? {
        if (!recording || !ready()) return null
        if (compStart >= 0) return compStart to compText
        val selected = if (selEnd > selStart) inner.selectedText()?.toString().orEmpty() else ""
        return selStart to selected
    }

    private inline fun <T> passThrough(block: () -> T): T {
        val result = block()
        if (recording) hostChanged()
        return result
    }

    private fun moveTo(cursor: Int) {
        selStart = cursor
        selEnd = cursor
    }

    private fun record(start: Int, removed: String, inserted: String, kind: EditKind) {
        if (!recording || removed == inserted) return
        history.record(TextEdit(start, removed, inserted, kind, clock()))
        onChanged()
    }

    /** Keeps a version before a typing pause, the first change, or a large deletion. */
    private fun checkpointBefore(kind: EditKind, removed: String) {
        if (!recording) return
        val now = clock()
        val last = history.lastEditAt
        val reason = when {
            last == null && history.versions.isEmpty() -> VersionReason.ORIGINAL
            kind == EditKind.DELETE && removed.length >= LARGE_DELETE -> VersionReason.BEFORE_DELETE
            last != null && now - last >= PAUSE_MS -> VersionReason.PAUSE
            else -> return
        }
        readAll()?.let { history.addVersion(it, now, reason) }
    }

    /** Makes sure the selection offsets are right, re-reading them from the field if needed. */
    private fun ready(): Boolean {
        if (known) return true
        val before = inner.textBeforeCursor(READ_LIMIT)?.toString() ?: return false
        if (before.length >= READ_LIMIT) return false
        val selected = inner.selectedText()?.length ?: 0
        selStart = before.length
        selEnd = selStart + selected
        compStart = -1
        compText = ""
        known = true
        return true
    }

    /** The field's text in [start, end), read around the cursor; null if it is too far away. */
    private fun readRange(start: Int, end: Int): String? {
        if (start < 0 || end < start) return null
        val from = minOf(start, selStart)
        val to = maxOf(end, selEnd)
        if (selStart - from > READ_LIMIT || to - selEnd > READ_LIMIT) return null
        val before = inner.textBeforeCursor(selStart - from)?.toString() ?: return null
        if (before.length != selStart - from) return null
        val selected = if (selEnd > selStart) inner.selectedText()?.toString() ?: return null else ""
        val after = inner.textAfterCursor(to - selEnd)?.toString() ?: return null
        if (after.length != to - selEnd) return null
        val window = before + selected + after
        return window.substring(start - from, end - from)
    }

    /** The whole field, or null when it is longer than IntentKey reads. */
    private fun readAll(): String? {
        val before = inner.textBeforeCursor(READ_LIMIT)?.toString() ?: return null
        val after = inner.textAfterCursor(READ_LIMIT)?.toString() ?: return null
        if (before.length >= READ_LIMIT || after.length >= READ_LIMIT) return null
        val selected = inner.selectedText()?.toString().orEmpty()
        return before + selected + after
    }

    companion object {
        /** Longest stretch read on either side of the cursor; longer documents get undo but no versions. */
        const val READ_LIMIT = 5000
        private const val PAUSE_MS = 4000L
        private const val LARGE_DELETE = 20
    }
}
