package ai.intentkey.core.predict

import ai.intentkey.core.layout.KeyboardLayouts
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WordDictionaryTest {

    private val dictionary = WordDictionary.build(
        sequenceOf("the" to 100, "they" to 50, "then" to 40, "there" to 60, "don't" to 30, "its" to 20, "it's" to 25, "I" to 90),
    )

    @Test
    fun `apostrophe and case variants share a key`() {
        assertEquals(listOf("don't"), dictionary.entries("dont").map { it.display })
        assertEquals(setOf("its", "it's"), dictionary.entries("its").map { it.display }.toSet())
        assertTrue(dictionary.contains("Don't"))
        assertTrue(dictionary.contains("i"))
    }

    @Test
    fun `completions come out by frequency`() {
        assertEquals(listOf("the", "there", "they"), dictionary.completions("the", 3).map { it.display })
    }

    @Test
    fun `fuzzy search finds transpositions and adjacent keys`() {
        val costs = CostModel(KeyboardLayouts.letterRows("en"))
        val found = HashMap<String, Float>()
        dictionary.fuzzy("teh", 1f, costs) { entries, cost -> entries.forEach { found[it.display] = cost } }
        assertEquals(0.6f, found["the"])
        val nearby = HashMap<String, Float>()
        dictionary.fuzzy("thw", 1f, costs) { entries, cost -> entries.forEach { nearby[it.display] = cost } }
        assertEquals(0.55f, nearby["the"])
    }
}

/** Behaviour against the real bundled dictionary, so ranking regressions show up in CI. */
class EnglishAutocorrectTest {

    private val engine: SuggestionEngine by lazy {
        val file = File("../app/src/main/assets/dict/en.tsv")
        check(file.exists()) { "Run tools/dictionary build first: ${file.absolutePath}" }
        val dictionary = file.useLines { WordDictionary.parse(it) }
        SuggestionEngine(dictionary, CostModel(KeyboardLayouts.letterRows("en")))
    }

    private fun correct(typed: String, userWords: Set<String> = emptySet()) =
        engine.suggest(typed, userWords, allowAutocorrect = true).autocorrect

    @Test
    fun `fixes common typos`() {
        assertEquals("the", correct("teh"))
        assertEquals("receive", correct("recieve"))
        assertEquals("definitely", correct("definately"))
        assertEquals("hello", correct("helo"))
        assertEquals("because", correct("becuase"))
        assertEquals("The", correct("Teh"))
        assertEquals("THE", correct("TEH"))
    }

    @Test
    fun `restores apostrophes and capitals`() {
        assertEquals("don't", correct("dont"))
        assertEquals("I'm", correct("im"))
        assertEquals("I", correct("i"))
        assertEquals("Friday", correct("friday"))
    }

    @Test
    fun `leaves valid and protected words alone`() {
        for (word in listOf("colour", "color", "the", "its", "were", "ill", "thx", "Maria", "okay", "gonna")) {
            assertNull(correct(word), "should not correct $word")
        }
        assertNull(correct("Zorvath", userWords = setOf("Zorvath")))
        assertNull(correct("dont", userWords = setOf("dont")))
    }

    @Test
    fun `does not guess when unsure or for short and numeric input`() {
        assertNull(correct("xq"))
        assertNull(correct("abc123"))
        assertNull(correct("iPhoneX"))
    }

    @Test
    fun `suggests completions while typing`() {
        val result = engine.suggest("tomor", emptySet(), allowAutocorrect = true)
        assertTrue(result.candidates.any { it.text == "tomorrow" }, result.candidates.toString())
        assertNull(result.autocorrect)
    }

    @Test
    fun `parses and looks up quickly enough for a keyboard`() {
        val started = System.nanoTime()
        repeat(200) { engine.suggest("recieve", emptySet(), allowAutocorrect = true) }
        val perCallMs = (System.nanoTime() - started) / 200 / 1_000_000.0
        assertTrue(perCallMs < 25, "suggest() took $perCallMs ms")
    }
}
