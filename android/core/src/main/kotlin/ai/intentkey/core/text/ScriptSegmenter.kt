package ai.intentkey.core.text

/** A run of text in one script, with a best-guess language for Latin-script runs. */
data class TextSegment(val start: Int, val end: Int, val text: String, val script: Character.UnicodeScript, val language: String?)

/**
 * Splits mixed-language and mixed-script text into segments for code-switch-aware translation:
 * segments already in the target language are locked by default, and non-Latin scripts are kept as
 * written unless the user asks to transliterate. Latin-script language guesses use short stop-word
 * lists, so they are conservative and leave unclear words unassigned.
 */
object ScriptSegmenter {

    private val stopwords: Map<String, Set<String>> = mapOf(
        "en" to setOf("the", "and", "is", "are", "you", "i", "to", "of", "in", "it", "that", "for", "with", "my", "we", "can", "will", "this", "be", "have", "not", "your", "me", "on", "at", "what", "how", "please", "thanks"),
        "es" to setOf("el", "la", "los", "las", "y", "es", "que", "de", "en", "un", "una", "por", "para", "con", "no", "mi", "tu", "muy", "pero", "como", "gracias", "hola", "está", "estoy", "qué", "nos", "vamos", "bueno"),
        "fr" to setOf("le", "la", "les", "et", "est", "que", "de", "des", "un", "une", "pour", "avec", "pas", "je", "tu", "nous", "vous", "mais", "comme", "merci", "bonjour", "très", "c'est", "oui"),
        "de" to setOf("der", "die", "das", "und", "ist", "nicht", "ich", "du", "wir", "sie", "ein", "eine", "mit", "für", "auf", "aber", "wie", "danke", "hallo", "sehr", "ja", "nein"),
    )
    private val wordRegex = Regex("""[\p{L}\p{M}'’]+""")

    fun segments(text: String): List<TextSegment> {
        if (text.isEmpty()) return emptyList()
        // First pass: words with script and language guesses.
        data class Token(val start: Int, val end: Int, val script: Character.UnicodeScript, val language: String?)
        val tokens = wordRegex.findAll(text).map { m ->
            val script = Character.UnicodeScript.of(m.value.codePointAt(0))
            val lower = m.value.lowercase()
            val language = if (script == Character.UnicodeScript.LATIN) stopwords.entries.firstOrNull { lower in it.value }?.key else null
            Token(m.range.first, m.range.last + 1, script, language)
        }.toList()
        if (tokens.isEmpty()) return emptyList()

        // Unassigned Latin words take the language of the nearest assigned neighbour in the same script.
        val languages = tokens.map { it.language }.toMutableList()
        for (i in tokens.indices) {
            if (languages[i] != null || tokens[i].script != Character.UnicodeScript.LATIN) continue
            val before = (i - 1 downTo 0).firstOrNull { tokens[it].script == tokens[i].script && languages[it] != null }
            val after = (i + 1 until tokens.size).firstOrNull { tokens[it].script == tokens[i].script && tokens[it].language != null }
            languages[i] = when {
                before != null && after != null -> if (i - before <= after - i) languages[before] else tokens[after].language
                before != null -> languages[before]
                after != null -> tokens[after].language
                else -> null
            }
        }

        val result = ArrayList<TextSegment>()
        var segStart = tokens.first().start
        var segEnd = tokens.first().end
        var segScript = tokens.first().script
        var segLanguage = languages.first()
        for (i in 1 until tokens.size) {
            val token = tokens[i]
            if (token.script == segScript && languages[i] == segLanguage) {
                segEnd = token.end
            } else {
                result += TextSegment(segStart, segEnd, text.substring(segStart, segEnd), segScript, segLanguage)
                segStart = token.start
                segEnd = token.end
                segScript = token.script
                segLanguage = languages[i]
            }
        }
        result += TextSegment(segStart, segEnd, text.substring(segStart, segEnd), segScript, segLanguage)
        return result
    }

    /** True when the text mixes scripts or Latin-script languages. */
    fun isMixed(text: String): Boolean {
        val segments = segments(text)
        return segments.map { it.script }.distinct().size > 1 || segments.mapNotNull { it.language }.distinct().size > 1
    }

    /** Ranges that should be locked when translating into [target]: segments already in that language, and other scripts. */
    fun lockedForTranslation(text: String, target: String, preserveScripts: Boolean): List<IntRange> =
        segments(text).filter { segment ->
            (segment.language == target && segments(text).size > 1) ||
                (preserveScripts && segment.script != Character.UnicodeScript.LATIN && segment.script != Character.UnicodeScript.COMMON)
        }.map { it.start until it.end }
}
