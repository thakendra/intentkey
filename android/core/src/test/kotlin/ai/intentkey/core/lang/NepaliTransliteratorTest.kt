package ai.intentkey.core.lang

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NepaliTransliteratorTest {

    private val t = NepaliTransliterator()
    private fun top(word: String) = t.candidates(word).first()

    @Test
    fun `common words use their standard spelling, whatever the romanization`() {
        assertEquals("कस्तो", top("kasto"))
        listOf("cha", "chha", "xa").forEach { assertEquals("छ", top(it), it) }
        assertEquals("तपाईं", top("tapai"))
        assertEquals("तपाईं", top("tapain"))
        assertEquals("धन्यवाद", top("dhanyawad"))
        assertEquals("हुन्छ", top("hunxa"))
        assertEquals("सक्दिन", top("sakdina"))
        assertEquals("दाइ", top("dai"))
        assertEquals(listOf("म", "मा"), t.candidates("ma").take(2), "both readings of ma are offered")
        assertEquals("मा", t.candidates("ma", sentenceStart = false).first(), "after a word, ma is the postposition मा")
    }

    @Test
    fun `other words follow phonetic rules with conjuncts and matras`() {
        assertEquals("कलम", top("kalam"))
        assertEquals("पसल", top("pasal"))
        assertEquals("खेल", top("khel"))
        assertEquals("झोला", top("jhola"))
        assertEquals("पुस्तक", top("pustak"))
        assertEquals("नदी", top("nadi"), "a final i is usually long")
        assertEquals("गर्छ", top("garcha"), "-cha verb endings are written with छ")
        assertEquals("चिसो", top("chiso"), "ch at the start is च")
        assertEquals("आउनु", top("aaunu"), "independent vowels after a vowel")
    }

    @Test
    fun `ambiguous sounds offer alternatives and capitals mark retroflex sounds`() {
        assertTrue("ठमेल" in t.candidates("thamel"), "थ/ठ both offered")
        assertEquals("काठ", top("kaaTh"), "a capital inside the word marks a retroflex sound")
        assertTrue("टमाटर" in t.candidates("TamaaTar"), "a first capital is usually auto-capitalization, so ट is offered, not forced")
        assertEquals("गर्न", top("garnaa".dropLast(1)), "a final a after a cluster is inherent")
        assertTrue(t.candidates("dal").contains("दाल"))
        assertTrue(t.candidates("patan").size > 1, "t and n are ambiguous")
        assertEquals(1, t.candidates("kalam").size, "no ambiguity, one candidate")
    }

    @Test
    fun `non-letters produce nothing`() {
        assertTrue(t.candidates("123").isEmpty())
        assertTrue(t.candidates("hi!").isEmpty())
        assertTrue(t.candidates("").isEmpty())
    }

    @Test
    fun `English loanwords stay as typed unless the lexicon knows them, and kept words stay`() {
        val english = setOf("meeting", "ma", "phone")
        val meeting = t.suggest("meeting", { it in english }, emptySet())
        assertNull(meeting.autocorrect, "a loanword is not converted on space")
        assertTrue(meeting.candidates.isNotEmpty(), "Devanagari is still offered")
        assertEquals("म", t.suggest("ma", { it in english }, emptySet()).autocorrect, "Nepali words win over English look-alikes")
        assertNull(t.suggest("kasto", { false }, setOf("kasto")).autocorrect)
        assertEquals("कस्तो", t.suggest("Kasto", { false }, emptySet()).autocorrect, "an auto-capitalized first letter is fine")
    }

    @Test
    fun `the user's own picks come first`() {
        val learned = NepaliTransliterator(mapOf("pasal" to "पसल्"))
        assertEquals("पसल्", learned.candidates("pasal").first())
    }
}
