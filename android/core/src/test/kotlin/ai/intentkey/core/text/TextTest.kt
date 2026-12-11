package ai.intentkey.core.text

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphemesTest {

    @Test
    fun `deletes whole emoji sequences and combining marks`() {
        val family = "👨‍👩‍👧"
        assertEquals(family.length, Graphemes.lastClusterLength("hi $family"))
        assertEquals("hi ", Graphemes.dropLast("hi $family"))
        assertEquals("go ", Graphemes.dropLast("go 🇪🇸"))
        val decomposedE = "é"
        assertEquals("caf", Graphemes.dropLast("caf$decomposedE"))
        assertEquals(0, Graphemes.lastClusterLength(""))
    }

    @Test
    fun `counts user perceived characters`() {
        assertEquals(3, Graphemes.count("a👍🏽b"))
    }
}

class ScopeFinderTest {

    private fun window(before: String, after: String = "", selected: String = "", selectionStart: Int = before.length) =
        TextWindow(before, selected, after, selectionStart, beforeTruncated = false, afterTruncated = false)

    @Test
    fun `uses the sentence just typed when the cursor follows it`() {
        val result = ScopeFinder.find(window("Hi there. can u send the file by friday? "), ScopeMode.AUTO, 1000, Locale.ENGLISH)
        val scope = assertIs<ScopeResult.Found>(result).scope
        assertEquals("can u send the file by friday?", scope.text)
        assertEquals(EditScope.Kind.SENTENCE, scope.kind)
        assertEquals(10, scope.start)
    }

    @Test
    fun `uses the sentence containing a mid-text cursor`() {
        val result = ScopeFinder.find(window("First one. Second ", "sentence here. Third."), ScopeMode.AUTO, 1000, Locale.ENGLISH)
        assertEquals("Second sentence here.", assertIs<ScopeResult.Found>(result).scope.text)
    }

    @Test
    fun `selection wins and is trimmed`() {
        val text = "Say hello to Maria "
        val result = ScopeFinder.find(
            TextWindow("Prefix: ", text, " suffix", 8, beforeTruncated = false, afterTruncated = false),
            ScopeMode.AUTO, 1000, Locale.ENGLISH,
        )
        val scope = assertIs<ScopeResult.Found>(result).scope
        assertEquals("Say hello to Maria", scope.text)
        assertEquals(8, scope.start)
        assertEquals(8 + scope.text.length, scope.end)
    }

    @Test
    fun `reports blank fields as empty`() {
        assertEquals(ScopeResult.Empty, ScopeFinder.find(window("   "), ScopeMode.AUTO, 1000, Locale.ENGLISH))
    }

    @Test
    fun `states the limit for long text instead of truncating`() {
        val long = "word ".repeat(400).trim() + "."
        val result = ScopeFinder.find(window(long), ScopeMode.AUTO, 1000, Locale.ENGLISH)
        val tooLong = assertIs<ScopeResult.TooLong>(result)
        assertEquals(1000, tooLong.max)
        assertTrue(tooLong.length > 1000)
    }

    @Test
    fun `draft mode refuses a window that was capped`() {
        val capped = TextWindow("abc", "", "", 900, beforeTruncated = true, afterTruncated = false)
        assertIs<ScopeResult.TooLong>(ScopeFinder.find(capped, ScopeMode.DRAFT, 1000, Locale.ENGLISH))
    }

    @Test
    fun `whole draft maps to absolute offsets`() {
        val result = ScopeFinder.find(window("  One. Two.", " Three. "), ScopeMode.DRAFT, 1000, Locale.ENGLISH)
        val scope = assertIs<ScopeResult.Found>(result).scope
        assertEquals("One. Two. Three.", scope.text)
        assertEquals(2, scope.start)
    }
}

class WordDiffTest {

    @Test
    fun `marks replaced words and rebuilds both texts`() {
        val original = "hey can u send me the report"
        val revision = "Hey, can you send me the report?"
        val diff = WordDiff.diff(original, revision)
        assertEquals(original, diff.originalView.joinToString("") { it.text })
        assertEquals(revision, diff.revisionView.joinToString("") { it.text })
        assertTrue(diff.hasChanges)
        assertTrue(diff.changeSummary().any { it.first == "u" && it.second == "you" })
    }

    @Test
    fun `identical text has no changes`() {
        val diff = WordDiff.diff("Same text.", "Same text.")
        assertEquals(listOf(DiffSegment(DiffSegment.Type.EQUAL, "Same text.")), diff.segments)
    }

    @Test
    fun `keeps emoji intact in tokens`() {
        assertEquals(listOf("ok", " ", "👍🏽"), WordDiff.tokenize("ok 👍🏽"))
        assertEquals(listOf("don't", " ", "go"), WordDiff.tokenize("don't go"))
    }
}

class RangeGuardTest {

    @Test
    fun `reads the original range when nothing moved`() {
        // Field: "Hello world. How are you" with the cursor at the end (24).
        val plan = RangeGuard.plan(13, 24, 24, 24)!!
        val text = RangeGuard.read(plan, 13, 24, 24, 24, before = "world. How are you", selected = "", after = "")
        assertEquals("How are you", text)
    }

    @Test
    fun `short reads are treated as stale`() {
        val plan = RangeGuard.plan(0, 10, 10, 10)!!
        assertNull(RangeGuard.read(plan, 0, 10, 10, 10, before = "short", selected = "", after = ""))
        assertNull(RangeGuard.read(plan, 0, 10, 10, 10, before = null, selected = "", after = ""))
    }

    @Test
    fun `reads ranges that include the selection`() {
        // Field "abcdefgh", selection [2,5) = "cde", range [1,7) = "bcdefg".
        val plan = RangeGuard.plan(1, 7, 2, 5)!!
        assertEquals(1, plan.beforeChars)
        assertEquals(2, plan.afterChars)
        assertEquals("bcdefg", RangeGuard.read(plan, 1, 7, 2, 5, before = "ab", selected = "cde", after = "fgh"))
    }
}
