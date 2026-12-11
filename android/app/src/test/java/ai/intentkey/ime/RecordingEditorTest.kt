package ai.intentkey.ime

import ai.intentkey.core.history.EditHistory
import ai.intentkey.core.history.VersionReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecordingEditorTest {

    private var now = 0L
    private val fake = FakeEditor("")
    private val recorder = RecordingEditor(fake, EditHistory(), clock = { now }, onChanged = {})
        .also { it.startSession(record = true, 0, 0) }

    /** Types a word the way the input controller does: composing updates, then commit and a space. */
    private fun type(word: String, committed: String = word) {
        for (i in 1..word.length) {
            recorder.setComposingText(word.substring(0, i))
            now += 100
        }
        recorder.commitText(committed)
        recorder.commitText(" ")
        now += 100
    }

    @Test
    fun `undo removes the last typed word and redo brings it back`() {
        type("hello")
        type("world")
        assertEquals("hello world ", fake.toString())
        assertEquals(HistoryResult.DONE, recorder.undo())
        assertEquals("hello ", fake.toString())
        assertEquals(6, recorder.cursor)
        assertEquals(HistoryResult.DONE, recorder.redo())
        assertEquals("hello world ", fake.toString())
    }

    @Test
    fun `undo reverts an autocorrection to what was typed`() {
        type("teh", committed = "the")
        assertEquals("the ", fake.toString())
        recorder.undo()
        assertEquals("teh", fake.toString())
        recorder.undo()
        assertEquals("", fake.toString())
        assertFalse(recorder.canUndo)
    }

    @Test
    fun `an AI rewrite is one step with versions before and after`() {
        type("i")
        type("dont")
        recorder.replaceRange(0, 6, "I don't.")
        assertEquals("I don't. ", fake.toString())
        recorder.undo()
        assertEquals("i dont ", fake.toString())
        val (_, versions) = recorder.versions()
        assertTrue(versions.any { it.reason == VersionReason.BEFORE_REPLACE && it.text == "i dont " })
        assertTrue(versions.any { it.reason == VersionReason.AFTER_REPLACE && it.text == "I don't. " })
    }

    @Test
    fun `text changed outside the keyboard is never overwritten`() {
        type("hello")
        fake.hostReplace("something else")
        recorder.hostChanged()
        assertEquals(HistoryResult.BLOCKED, recorder.undo())
        assertEquals("something else", fake.toString())
        assertFalse(recorder.canUndo, "stale steps are dropped, so Undo is disabled")
    }

    @Test
    fun `restoring a version replaces the field and can be undone`() {
        type("first")
        now += 10_000 // A pause keeps a version before the next word.
        type("draft")
        val (current, versions) = recorder.versions()
        assertEquals("first draft ", current)
        val earlier = versions.first { it.text == "first " }
        assertEquals(HistoryResult.DONE, recorder.restore(earlier.id))
        assertEquals("first ", fake.toString())
        recorder.undo()
        assertEquals("first draft ", fake.toString())
    }

    @Test
    fun `nothing is recorded in sensitive fields`() {
        val secret = FakeEditor("")
        val off = RecordingEditor(secret, EditHistory(), clock = { now }, onChanged = {}).also { it.startSession(record = false, 0, 0) }
        off.setComposingText("hunter2")
        off.commitText("hunter2")
        assertEquals("hunter2", secret.toString())
        assertFalse(off.canUndo)
        assertTrue(off.versions().second.isEmpty())
    }

    @Test
    fun `backspaces and deletions are undoable`() {
        type("keep")
        type("this")
        recorder.deleteBeforeCursor(1)
        recorder.deleteBeforeCursor(1)
        assertEquals("keep thi", fake.toString())
        recorder.undo()
        assertEquals("keep this ", fake.toString())
    }
}
