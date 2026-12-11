package ai.intentkey.core.history

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditHistoryTest {

    private fun typing(start: Int, removed: String, inserted: String, at: Long) = TextEdit(start, removed, inserted, EditKind.TYPING, at)

    /** Types [word] letter by letter as composing updates, then a space, starting at [start]. */
    private fun EditHistory.typeWord(start: Int, word: String, at: Long): Long {
        var t = at
        for (i in word.indices) record(typing(start, word.substring(0, i), word.substring(0, i + 1), t++))
        record(typing(start + word.length, "", " ", t++))
        return t
    }

    @Test
    fun `each typed word with its space is one undo step`() {
        val history = EditHistory()
        var t = history.typeWord(0, "hello", 0)
        history.typeWord(6, "world", t)
        assertEquals(TextEdit(6, "", "world ", EditKind.TYPING, history.peekUndo()!!.atMillis), history.peekUndo())
        history.commitUndo()
        assertEquals("hello ", history.peekUndo()!!.inserted)
    }

    @Test
    fun `a correction is its own step and takes the separator that triggered it`() {
        val history = EditHistory()
        var t = 0L
        for (i in "teh".indices) history.record(typing(0, "teh".substring(0, i), "teh".substring(0, i + 1), t++))
        history.record(TextEdit(0, "teh", "the", EditKind.CORRECTION, t++))
        history.record(typing(3, "", " ", t++))
        val correction = history.peekUndo()!!
        assertEquals(EditKind.CORRECTION, correction.kind)
        assertEquals("teh", correction.removed)
        assertEquals("the ", correction.inserted)
        history.commitUndo()
        assertEquals("teh", history.peekUndo()!!.inserted)
    }

    @Test
    fun `backspaces merge, and typing then erasing a word leaves no step`() {
        val history = EditHistory()
        history.record(TextEdit(9, "o", "", EditKind.DELETE, 0))
        history.record(TextEdit(8, "l", "", EditKind.DELETE, 1))
        assertEquals(TextEdit(8, "lo", "", EditKind.DELETE, 1), history.peekUndo())

        val fresh = EditHistory()
        fresh.record(typing(0, "", "h", 0))
        fresh.record(typing(0, "h", "hi", 1))
        fresh.record(TextEdit(0, "hi", "h", EditKind.DELETE, 2))
        fresh.record(TextEdit(0, "h", "", EditKind.DELETE, 3))
        assertFalse(fresh.canUndo)
    }

    @Test
    fun `a pause starts a new step`() {
        val history = EditHistory(mergeWindowMs = 1000)
        history.record(typing(0, "", "a", 0))
        history.record(typing(1, "", "b", 5000))
        history.commitUndo()
        assertEquals("a", history.peekUndo()!!.inserted)
    }

    @Test
    fun `redo reapplies an undone step and any new change clears it`() {
        val history = EditHistory()
        history.record(TextEdit(0, "i dont", "I don't", EditKind.REPLACE, 0))
        val undone = history.commitUndo()!!
        assertTrue(history.canRedo)
        assertEquals(undone, history.peekRedo())
        history.commitRedo()
        assertEquals(undone, history.peekUndo())
        history.commitUndo()
        history.record(typing(0, "", "x", 10))
        assertFalse(history.canRedo)
    }

    @Test
    fun `after undo, the next typing does not merge into the older step`() {
        val history = EditHistory()
        history.record(typing(0, "", "ab", 0))
        history.record(typing(2, "", "cd", 1))
        history.commitUndo()
        history.record(typing(2, "", "e", 2))
        assertEquals("e", history.peekUndo()!!.inserted)
    }

    @Test
    fun `replacements never merge`() {
        val history = EditHistory()
        history.record(TextEdit(0, "a", "b", EditKind.REPLACE, 0))
        history.record(typing(1, "", "c", 1))
        assertEquals(EditKind.TYPING, history.peekUndo()!!.kind)
        history.commitUndo()
        assertEquals(EditKind.REPLACE, history.peekUndo()!!.kind)
    }

    @Test
    fun `versions are newest first, skip duplicates and are capped`() {
        val history = EditHistory(maxVersions = 2)
        history.addVersion("a", 0, VersionReason.ORIGINAL)
        history.addVersion("a", 1, VersionReason.PAUSE)
        history.addVersion("b", 2, VersionReason.BEFORE_REPLACE)
        history.addVersion("c", 3, VersionReason.AFTER_REPLACE)
        assertEquals(listOf("c", "b"), history.versions.map { it.text })
        history.clear()
        assertNull(history.peekUndo())
        assertTrue(history.versions.isEmpty())
    }
}
