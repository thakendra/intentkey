package ai.intentkey.ime

/** An in-memory editor that behaves like a simple Android EditText for keyboard logic tests. */
class FakeEditor(initial: String = "", var capsAtStart: Boolean = true) : Editor {
    val text = StringBuilder(initial)
    var selectionStart = initial.length
    var selectionEnd = initial.length
    private var composingStart = -1
    private var composingEnd = -1
    val actions = ArrayList<Int>()

    /** Lets tests simulate the host app editing text behind the keyboard's back. */
    fun hostReplace(newText: String) {
        text.setLength(0)
        text.append(newText)
        selectionStart = newText.length
        selectionEnd = newText.length
        composingStart = -1
        composingEnd = -1
    }

    /** Lets tests simulate the host app leaving a composing region (possibly empty) behind. */
    fun hostComposingRegion(start: Int, end: Int) {
        composingStart = start
        composingEnd = end
    }

    override fun textBeforeCursor(length: Int): CharSequence = text.substring(maxOf(0, selectionStart - length), selectionStart)
    override fun textAfterCursor(length: Int): CharSequence = text.substring(selectionEnd, minOf(text.length, selectionEnd + length))
    override fun selectedText(): CharSequence = text.substring(selectionStart, selectionEnd)

    override fun commitText(text: CharSequence): Boolean {
        replaceCurrent(text.toString())
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun setComposingText(text: CharSequence): Boolean {
        val start = if (composingStart >= 0) composingStart else selectionStart
        replaceCurrent(text.toString())
        composingStart = start
        composingEnd = start + text.length
        return true
    }

    override fun finishComposingText(): Boolean {
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun deleteBeforeCursor(length: Int): Boolean {
        val start = maxOf(0, selectionStart - length)
        text.delete(start, selectionStart)
        selectionStart = start
        selectionEnd = start
        return true
    }

    /** Like BaseInputConnection, moving the selection leaves any composing region in place. */
    override fun setSelection(start: Int, end: Int): Boolean {
        selectionStart = start
        selectionEnd = end
        return true
    }

    override fun sendDeleteKey() {
        if (selectionStart > 0) deleteBeforeCursor(1)
    }

    override fun sendNewline() {
        commitText("\n")
    }

    override fun performEditorAction(actionId: Int): Boolean {
        actions += actionId
        return true
    }

    override fun beginBatchEdit() = Unit
    override fun endBatchEdit() = Unit

    override fun capitalizeAtCursor(): Boolean {
        if (!capsAtStart) return false
        val before = text.substring(0, selectionStart).trimEnd()
        return before.isEmpty() || before.last() in ".!?"
    }

    private fun replaceCurrent(replacement: String) {
        val (start, end) = if (composingStart >= 0) composingStart to composingEnd else selectionStart to selectionEnd
        text.replace(start, end, replacement)
        selectionStart = start + replacement.length
        selectionEnd = selectionStart
    }

    override fun toString() = text.toString()
}
