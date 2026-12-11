package ai.intentkey.core.predict

import kotlin.math.ln

data class Suggestion(val text: String, val kind: Kind, val score: Double, val cost: Float = 0f) {
    enum class Kind { TYPED, EXACT, CORRECTION, COMPLETION, USER }
}

data class SuggestionResult(
    val typed: String,
    val typedIsValid: Boolean,
    /** Ranked candidates, excluding the literal typed word. */
    val candidates: List<Suggestion>,
    /** The word to commit instead of [typed] when the user types a separator, or null. */
    val autocorrect: String?,
) {
    companion object {
        val Empty = SuggestionResult("", typedIsValid = true, candidates = emptyList(), autocorrect = null)
    }
}

/**
 * Local suggestions and conservative autocorrect for one language.
 *
 * Autocorrect only fires when the typed word is unknown, the best candidate is a small edit away,
 * and it clearly beats the runner-up. Words the user has protected (by undoing a correction or adding
 * them) are never corrected.
 */
class SuggestionEngine(
    private val dictionary: WordDictionary,
    private val costs: CostModel,
) {

    private enum class CasePattern { LOWER, CAPITALIZED, UPPER, MIXED }

    fun suggest(
        typed: String,
        userWords: Set<String>,
        allowAutocorrect: Boolean,
        limit: Int = 3,
    ): SuggestionResult {
        if (typed.isEmpty()) return SuggestionResult.Empty
        val pattern = casePattern(typed)
        val key = WordDictionary.normalize(typed)
        if (key.isEmpty()) return SuggestionResult(typed, true, emptyList(), null)

        val hasDigit = typed.any { it.isDigit() }
        val userKeys = userWords.mapTo(HashSet()) { WordDictionary.normalize(it) }
        val exactEntries = dictionary.entries(key)
        val typedIsValid = hasDigit || isValid(typed, key, exactEntries, userWords, userKeys)

        val scored = HashMap<String, Suggestion>()
        fun offer(display: String, kind: Suggestion.Kind, score: Double, cost: Float) {
            val text = applyCase(display, pattern)
            if (text == typed) return
            val existing = scored[text.lowercase()]
            if (existing == null || existing.score < score) scored[text.lowercase()] = Suggestion(text, kind, score, cost)
        }

        for (entry in exactEntries) {
            val cost = if (entry.display.equals(typed, ignoreCase = true)) 0f else APOSTROPHE_COST
            offer(entry.display, Suggestion.Kind.EXACT, score(entry.frequency, cost), cost)
        }

        val maxCost = when {
            key.length <= 2 -> 0.6f
            key.length <= 4 -> 1.1f
            key.length <= 7 -> 1.6f
            else -> 2.1f
        }
        val prefixNodes = ArrayList<Pair<Int, Float>>()
        dictionary.fuzzy(
            inputKey = key,
            maxCost = maxCost,
            costs = costs,
            prefixMaxCost = if (key.length >= 4) 0.6f else if (key.length >= 2) 0f else -1f,
            onPrefix = { node, cost -> prefixNodes += node to cost },
        ) { entries, cost ->
            if (cost == 0f) return@fuzzy
            for (entry in entries) offer(entry.display, Suggestion.Kind.CORRECTION, score(entry.frequency, cost), cost)
        }

        prefixNodes.sortedBy { it.second }.take(6).forEach { (node, cost) ->
            for (entry in dictionary.topEntriesUnder(node, 3)) {
                if (WordDictionary.normalize(entry.display) == key) continue
                offer(entry.display, Suggestion.Kind.COMPLETION, score(entry.frequency, cost) - COMPLETION_PENALTY, cost)
            }
        }

        for (word in userWords) {
            val wordKey = WordDictionary.normalize(word)
            if (wordKey == key) continue
            if (wordKey.startsWith(key) && key.length >= 2) {
                offer(word, Suggestion.Kind.USER, score(USER_WORD_FREQUENCY, 0f) - COMPLETION_PENALTY, 0f)
            }
        }

        val ranked = scored.values.sortedByDescending { it.score }
        val autocorrect = if (allowAutocorrect && pattern != CasePattern.MIXED && !hasDigit) {
            chooseAutocorrect(typed, key, typedIsValid, exactEntries, ranked, pattern, userKeys)
        } else {
            null
        }
        val candidates = buildList {
            autocorrect?.let { correction -> ranked.firstOrNull { it.text == correction }?.let(::add) }
            ranked.filter { it.text != autocorrect }.take(limit).forEach(::add)
        }.take(limit)
        return SuggestionResult(typed, typedIsValid, candidates, autocorrect)
    }

    private fun chooseAutocorrect(
        typed: String,
        key: String,
        typedIsValid: Boolean,
        exactEntries: List<WordDictionary.Entry>,
        ranked: List<Suggestion>,
        pattern: CasePattern,
        userKeys: Set<String>,
    ): String? {
        if (key in userKeys) return null
        if (typedIsValid) {
            // Same word, better form: "i" â†’ "I", "monday" â†’ "Monday", "wont" â†’ "won't".
            if (exactEntries.isEmpty()) return null
            val typedEntry = exactEntries.firstOrNull { it.display == typed }
                ?: exactEntries.firstOrNull { it.display.equals(typed, ignoreCase = true) }
            if (typedEntry != null && pattern == CasePattern.LOWER &&
                exactEntries.all { it.display.first().isUpperCase() }
            ) {
                return applyCase(exactEntries.maxBy { it.frequency }.display, pattern).takeIf { it != typed }
            }
            val dominant = exactEntries.maxBy { it.frequency }
            if (typedEntry != null && dominant !== typedEntry &&
                dominant.frequency >= typedEntry.frequency * DOMINANT_FORM_RATIO
            ) {
                return applyCase(dominant.display, pattern)
            }
            return null
        }
        if (key.length < 2) return null
        // Same letters, missing apostrophe ("im" → "I'm", "dont" → "don't"): restore it.
        exactEntries.maxByOrNull { it.frequency }?.let { return applyCase(it.display, pattern) }
        val corrections = ranked.filter { it.kind == Suggestion.Kind.EXACT || it.kind == Suggestion.Kind.CORRECTION }
        val best = corrections.firstOrNull() ?: return null
        val bestCost = best.cost
        val allowed = when {
            key.length == 2 -> APOSTROPHE_COST
            key.length == 3 -> 0.6f
            key.length <= 5 -> 1.0f
            else -> 1.6f
        }
        if (bestCost > allowed) return null
        val runnerUp = corrections.getOrNull(1)
        if (runnerUp != null && best.score - runnerUp.score < CONFIDENCE_MARGIN) return null
        val frequency = dictionary.entries(WordDictionary.normalize(best.text))
            .maxOfOrNull { it.frequency } ?: 0
        if (frequency < MIN_AUTOCORRECT_FREQUENCY) return null
        return best.text
    }

    private fun isValid(
        typed: String,
        key: String,
        exactEntries: List<WordDictionary.Entry>,
        userWords: Set<String>,
        userKeys: Set<String>,
    ): Boolean {
        if (key in userKeys || userWords.any { it.equals(typed, ignoreCase = true) }) return true
        if (exactEntries.any { it.display.equals(typed, ignoreCase = true) }) return true
        for (suffix in listOf("'s", "â€™s")) {
            if (typed.length > 2 && typed.endsWith(suffix, ignoreCase = true)) {
                val base = typed.dropLast(2)
                if (dictionary.contains(base) || WordDictionary.normalize(base) in userKeys) return true
            }
        }
        if ('-' in typed) {
            val parts = typed.split('-').filter { it.isNotEmpty() }
            if (parts.isNotEmpty() && parts.all { dictionary.contains(it) || WordDictionary.normalize(it) in userKeys }) {
                return true
            }
        }
        return false
    }

    private fun score(frequency: Int, cost: Float): Double = ln(1.0 + frequency) - COST_WEIGHT * cost

    private fun casePattern(word: String): CasePattern {
        val letters = word.filter { it.isLetter() }
        if (letters.isEmpty()) return CasePattern.LOWER
        return when {
            letters.length >= 2 && letters.all { it.isUpperCase() } -> CasePattern.UPPER
            letters.all { it.isLowerCase() } -> CasePattern.LOWER
            letters.first().isUpperCase() && letters.drop(1).all { it.isLowerCase() } -> CasePattern.CAPITALIZED
            else -> CasePattern.MIXED
        }
    }

    private fun applyCase(display: String, pattern: CasePattern): String = when (pattern) {
        CasePattern.UPPER -> display.uppercase()
        CasePattern.CAPITALIZED -> display.replaceFirstChar { it.titlecase() }
        else -> display
    }

    companion object {
        private const val COST_WEIGHT = 3.0
        private const val APOSTROPHE_COST = 0.15f
        private const val COMPLETION_PENALTY = 2.2
        private const val CONFIDENCE_MARGIN = 0.7
        private const val MIN_AUTOCORRECT_FREQUENCY = 60
        private const val DOMINANT_FORM_RATIO = 8
        private const val USER_WORD_FREQUENCY = 5_000
    }
}
