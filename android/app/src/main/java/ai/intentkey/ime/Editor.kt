package ai.intentkey.ime

import android.view.KeyEvent
import android.view.inputmethod.InputConnection

/**
 * The subset of the host editor the keyboard uses. Abstracted from [InputConnection] so typing and
 * replacement logic can be tested against a fake editor.
 */
interface Editor {
    fun textBeforeCursor(length: Int): CharSequence?
    fun textAfterCursor(length: Int): CharSequence?
    fun selectedText(): CharSequence?
    /** Commits [text], replacing any composing text or selection, and leaves the cursor after it. */
    fun commitText(text: CharSequence): Boolean
    fun setComposingText(text: CharSequence): Boolean
    fun finishComposingText(): Boolean
    fun deleteBeforeCursor(length: Int): Boolean
    fun setSelection(start: Int, end: Int): Boolean
    fun sendDeleteKey()
    fun sendNewline()
    fun performEditorAction(actionId: Int): Boolean
    fun beginBatchEdit()
    fun endBatchEdit()
    /** Whether the field wants a capital letter at the cursor (uses the field's own caps flags). */
    fun capitalizeAtCursor(): Boolean

    /**
     * Replaces the text in [start, end) with [text]. Any composing region is cleared first:
     * commitText replaces a composing region in preference to the selection, and apps can leave
     * one behind (even an empty one at the cursor), which would make the text land at the cursor
     * instead of replacing the range.
     */
    fun replaceRange(start: Int, end: Int, text: CharSequence) {
        beginBatchEdit()
        finishComposingText()
        setSelection(start, end)
        commitText(text)
        endBatchEdit()
    }
}

class ConnectionEditor(
    private val connection: InputConnection,
    private val inputType: Int,
    private val sendKeyChar: (Char) -> Unit,
) : Editor {
    override fun textBeforeCursor(length: Int): CharSequence? =
        if (length <= 0) "" else connection.getTextBeforeCursor(length, 0)

    override fun textAfterCursor(length: Int): CharSequence? =
        if (length <= 0) "" else connection.getTextAfterCursor(length, 0)

    override fun selectedText(): CharSequence? = connection.getSelectedText(0)
    override fun commitText(text: CharSequence) = connection.commitText(text, 1)
    override fun setComposingText(text: CharSequence) = connection.setComposingText(text, 1)
    override fun finishComposingText() = connection.finishComposingText()
    override fun deleteBeforeCursor(length: Int) = connection.deleteSurroundingText(length, 0)
    override fun setSelection(start: Int, end: Int) = connection.setSelection(start, end)

    override fun sendDeleteKey() {
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
    }

    override fun sendNewline() = sendKeyChar('\n')
    override fun performEditorAction(actionId: Int) = connection.performEditorAction(actionId)
    override fun beginBatchEdit() { connection.beginBatchEdit() }
    override fun endBatchEdit() { connection.endBatchEdit() }
    override fun capitalizeAtCursor(): Boolean = connection.getCursorCapsMode(inputType) != 0
}
