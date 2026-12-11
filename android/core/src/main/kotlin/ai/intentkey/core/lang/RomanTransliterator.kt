package ai.intentkey.core.lang

import ai.intentkey.core.predict.Suggestion
import ai.intentkey.core.predict.SuggestionResult

/**
 * Typing a language in Roman letters and getting its own script, on the device: Nepali and Hindi
 * (Devanagari), Bengali and Urdu. Common words come from a built-in lexicon with their standard
 * spelling; other words go through phonetic rules. The user's own picks are remembered and win.
 */
abstract class RomanTransliterator(
    /** Words the user has chosen before, for this language: romanized key → their choice. */
    protected val memory: Map<String, String>,
) {
    abstract val language: String
    /** What "." types: the danda "।" or the Urdu full stop "۔". */
    abstract val fullStop: String
    protected abstract val lexicon: Map<String, List<String>>

    /** Readings that win when the word follows another word (postpositions such as Nepali "ma" → मा). */
    protected open val afterAWord: Map<String, String> = emptyMap()

    /** Lexicon and memory keys fold the common spelling variants (lowercase, ee → ii, …). */
    abstract fun key(word: String): String

    /** Candidates from the phonetic rules, best first. */
    protected abstract fun ruleCandidates(word: String, limit: Int): List<String>

    /**
     * Ranked candidates for one romanized word (at most [limit]). [sentenceStart] picks between
     * readings that depend on position.
     */
    fun candidates(word: String, limit: Int = 4, sentenceStart: Boolean = true): List<String> {
        if (word.isEmpty() || word.any { it !in 'a'..'z' && it !in 'A'..'Z' }) return emptyList()
        val key = key(word)
        val out = LinkedHashSet<String>()
        memory[key]?.let(out::add)
        if (!sentenceStart) afterAWord[key]?.let(out::add)
        lexicon[key]?.let(out::addAll)
        out.addAll(ruleCandidates(word, limit))
        return out.take(limit)
    }

    /**
     * Suggestions for the keyboard strip. The top candidate replaces the romanized word on space,
     * unless the word is a valid English word the lexicon doesn't know (a loanword like "meeting"
     * stays as typed; the script is still offered) or the user kept it.
     */
    fun suggest(typed: String, isEnglishWord: (String) -> Boolean, kept: Set<String>, sentenceStart: Boolean = true): SuggestionResult {
        val list = candidates(typed, sentenceStart = sentenceStart)
        if (list.isEmpty()) return SuggestionResult(typed, typedIsValid = true, candidates = emptyList(), autocorrect = null)
        val key = key(typed)
        val known = key in lexicon || key in memory
        val keepRoman = typed.lowercase() in kept || (!known && isEnglishWord(typed))
        val suggestions = list.mapIndexed { i, text ->
            Suggestion(text, if (known && i == 0) Suggestion.Kind.EXACT else Suggestion.Kind.CORRECTION, score = 1.0 - i * 0.1)
        }
        return SuggestionResult(typed, typedIsValid = keepRoman, candidates = suggestions, autocorrect = if (keepRoman) null else list.first())
    }

    companion object {
        /** Languages typed in Roman letters and shown in their own script. */
        val LANGUAGES = setOf("ne", "hi", "bn", "ur")

        fun forLanguage(language: String, memory: Map<String, String> = emptyMap()): RomanTransliterator? {
            val own = memoryFor(language, memory)
            return when (language) {
                "ne" -> NepaliTransliterator(own)
                "hi" -> HindiTransliterator(own)
                "bn" -> BengaliTransliterator(own)
                "ur" -> UrduTransliterator(own)
                else -> null
            }
        }

        /** Stored picks are shared in one map; Nepali keys are unprefixed (the first language), others "hi:…". */
        fun memoryKey(language: String, key: String): String = if (language == "ne") key else "$language:$key"

        fun memoryFor(language: String, all: Map<String, String>): Map<String, String> =
            if (language == "ne") {
                all.filterKeys { ':' !in it }
            } else {
                val prefix = "$language:"
                all.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
            }

        /** Builds a lexicon from "roman1|roman2" to "spelling1|spelling2" entries. */
        internal fun lex(key: (String) -> String, vararg entries: Pair<String, String>): Map<String, List<String>> {
            val map = LinkedHashMap<String, MutableList<String>>()
            for ((romans, spellings) in entries) {
                for (roman in romans.split('|')) {
                    val list = map.getOrPut(key(roman)) { ArrayList() }
                    spellings.split('|').forEach { if (it !in list) list += it }
                }
            }
            return map
        }
    }
}
