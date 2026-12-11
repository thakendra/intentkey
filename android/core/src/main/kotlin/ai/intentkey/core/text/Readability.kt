package ai.intentkey.core.text

import kotlin.math.roundToInt

enum class ReadingBand { VERY_EASY, EASY, STANDARD, DIFFICULT, VERY_DIFFICULT }

/** Grade is a school-grade estimate where the formula supports the language, otherwise null. */
data class ReadingLevel(val grade: Int?, val band: ReadingBand)

/**
 * Reading level for the Simplify slider and the before/after shown in its preview. English uses
 * Flesch–Kincaid; Spanish uses Fernández Huerta; other languages fall back to sentence and word length.
 */
object Readability {

    private val sentenceSplit = Regex("""[.!?…]+|\n+""")
    private val word = Regex("""[\p{L}\p{N}'’-]+""")
    private val vowelGroups = Regex("""[aeiouyáéíóúü]+""")

    fun measure(text: String, language: String): ReadingLevel {
        val words = word.findAll(text).map { it.value }.toList()
        if (words.isEmpty()) return ReadingLevel(null, ReadingBand.STANDARD)
        val sentences = sentenceSplit.split(text).count { it.isNotBlank() }.coerceAtLeast(1)
        val syllables = words.sumOf { syllables(it, language) }
        val wordsPerSentence = words.size.toDouble() / sentences
        val syllablesPerWord = syllables.toDouble() / words.size
        return when (language) {
            "en" -> {
                val grade = (0.39 * wordsPerSentence + 11.8 * syllablesPerWord - 15.59).roundToInt().coerceIn(1, 18)
                ReadingLevel(grade, band(grade))
            }
            "es" -> {
                val ease = 206.84 - 60 * syllablesPerWord - 1.02 * wordsPerSentence
                val grade = ((100 - ease) / 6).roundToInt().coerceIn(1, 18)
                ReadingLevel(grade, band(grade))
            }
            else -> {
                val longWords = words.count { it.length > 6 }.toDouble() / words.size
                val index = wordsPerSentence + longWords * 100 // LIX
                val bandValue = when {
                    index < 25 -> ReadingBand.VERY_EASY
                    index < 35 -> ReadingBand.EASY
                    index < 45 -> ReadingBand.STANDARD
                    index < 55 -> ReadingBand.DIFFICULT
                    else -> ReadingBand.VERY_DIFFICULT
                }
                ReadingLevel(null, bandValue)
            }
        }
    }

    /** Maps the 1–5 Simplify slider to a target grade. */
    fun targetGrade(level: Int): Int = when (level.coerceIn(1, 5)) {
        1 -> 3
        2 -> 5
        3 -> 7
        4 -> 9
        else -> 12
    }

    private fun band(grade: Int) = when {
        grade <= 3 -> ReadingBand.VERY_EASY
        grade <= 6 -> ReadingBand.EASY
        grade <= 9 -> ReadingBand.STANDARD
        grade <= 12 -> ReadingBand.DIFFICULT
        else -> ReadingBand.VERY_DIFFICULT
    }

    internal fun syllables(word: String, language: String): Int {
        val w = word.lowercase().filter { it.isLetter() }
        if (w.isEmpty()) return 0
        var count = vowelGroups.findAll(w).count()
        if (language == "en" && w.endsWith("e") && !w.endsWith("le") && count > 1) count--
        return count.coerceAtLeast(1)
    }
}
