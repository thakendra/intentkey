package ai.intentkey.core.lock

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class LockKind {
    @SerialName("phrase") PHRASE,
    @SerialName("link") LINK,
    @SerialName("email") EMAIL,
    @SerialName("mention") MENTION,
    @SerialName("amount") AMOUNT,
    @SerialName("date_time") DATE_TIME,
    @SerialName("number") NUMBER,
    @SerialName("name") NAME,
    @SerialName("negation") NEGATION,
    /** A span the user pinned as an Intent Anchor. */
    @SerialName("anchor") ANCHOR,
}

/** A value in the user's text that a rewrite or translation must not change. */
data class ProtectedSpan(
    val start: Int,
    val end: Int,
    val text: String,
    val kind: LockKind,
    /** Pinned by the user (an Intent Anchor) rather than found automatically. Weighs more and always needs review. */
    val userPinned: Boolean = false,
)

/** Which categories Meaning Lock protects. Mirrors the toggles in Voice & Meaning Lock settings. */
data class LockSettings(
    val names: Boolean = true,
    val numbers: Boolean = true,
    val dates: Boolean = true,
    val links: Boolean = true,
    val negation: Boolean = true,
    val phrases: List<String> = emptyList(),
) {
    companion object {
        val Off = LockSettings(names = false, numbers = false, dates = false, links = false, negation = false)
    }
}

/**
 * Finds protected values in a draft. Detection is heuristic and errs toward protecting too much:
 * an extra lock only means the user is asked to confirm, while a missed one could let meaning drift.
 */
class ProtectedSpanExtractor(
    private val words: WordLookup = WordLookup { _, _ -> null },
) {

    /** Answers whether a lower-case word is an ordinary dictionary word, or null without a dictionary. */
    fun interface WordLookup {
        fun isCommonWord(word: String, language: String): Boolean?
    }

    /**
     * [userAnchors] are ranges the user pinned in [text]. They are claimed first, so automatic
     * detection never splits or overrides them.
     */
    fun extract(
        text: String,
        language: String,
        settings: LockSettings,
        userAnchors: List<IntRange> = emptyList(),
    ): List<ProtectedSpan> {
        val found = ArrayList<ProtectedSpan>()
        fun claim(start: Int, end: Int, kind: LockKind, pinned: Boolean = false) {
            if (start >= end) return
            if (found.any { it.start < end && start < it.end }) return
            found += ProtectedSpan(start, end, text.substring(start, end), kind, pinned)
        }

        for (range in userAnchors) {
            val start = range.first.coerceIn(0, text.length)
            val end = (range.last + 1).coerceIn(start, text.length)
            // Trim whitespace so an anchor on "I will " still matches "I will" in the output.
            var s = start
            var e = end
            while (s < e && text[s].isWhitespace()) s++
            while (e > s && text[e - 1].isWhitespace()) e--
            claim(s, e, LockKind.ANCHOR, pinned = true)
        }

        for (phrase in settings.phrases) {
            if (phrase.isBlank()) continue
            var index = text.indexOf(phrase, ignoreCase = true)
            while (index >= 0) {
                claim(index, index + phrase.length, LockKind.PHRASE)
                index = text.indexOf(phrase, index + phrase.length, ignoreCase = true)
            }
        }
        if (settings.links) {
            URL.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.LINK) }
            EMAIL.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.EMAIL) }
            MENTION.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.MENTION) }
            // Bare domains are matched after emails so "a@b.com" stays one email span.
            BARE_DOMAIN.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.LINK) }
        }
        if (settings.numbers) {
            AMOUNT_PREFIX.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.AMOUNT) }
            AMOUNT_SUFFIX.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.AMOUNT) }
        }
        if (settings.dates) {
            for (pattern in listOf(TIME_AMPM, TIME_COLON, TIME_FRENCH, DATE_NUMERIC, ORDINAL_DAY)) {
                pattern.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.DATE_TIME) }
            }
            for (span in dateWordSpans(text, language)) claim(span.first, span.second, LockKind.DATE_TIME)
        }
        if (settings.numbers) {
            NUMBER.findAll(text).forEach { claim(it.range.first, it.range.last + 1, LockKind.NUMBER) }
        }
        if (settings.names) {
            for (span in nameSpans(text, language)) claim(span.first, span.second, LockKind.NAME)
        }
        if (settings.negation) {
            for (span in negationSpans(text, language)) claim(span.first, span.second, LockKind.NEGATION)
        }
        return found.sortedBy { it.start }
    }

    private fun dateWordSpans(text: String, language: String): List<Pair<Int, Int>> {
        val words = Lexicons.dateWords(language)
        if (words.isEmpty()) return emptyList()
        val result = ArrayList<Pair<Int, Int>>()
        val lower = text.lowercase()
        for ((word, _) in words) {
            var index = lower.indexOf(word)
            while (index >= 0) {
                val end = index + word.length
                if (isWordBoundary(lower, index, end) && dateWordCounts(text, index, end, language, word)) {
                    result += index to end
                }
                index = lower.indexOf(word, end)
            }
        }
        return result
    }

    private fun dateWordCounts(text: String, start: Int, end: Int, language: String, word: String): Boolean {
        if (language != "en") return true
        val capitalized = text[start].isUpperCase()
        // English months and weekdays are capitalized; lower-case "may"/"march" are verbs.
        val isRelative = word in setOf("today", "tomorrow", "yesterday", "tonight")
        if (!isRelative && !capitalized) return false
        // A capital alone does not settle "May I…" or "March on!" at the start of a sentence.
        if (word in Lexicons.ambiguousEnglishMonths && isSentenceInitial(text, start)) {
            val window = text.substring(maxOf(0, start - 4), minOf(text.length, end + 4))
            return window.any { it.isDigit() }
        }
        return true
    }

    /**
     * Capitalized words that are probably names. Mid-sentence capitals count as names. A sentence's
     * first word counts only when a dictionary says it is not an ordinary word. German capitalizes
     * every noun, so there only acronyms are detected and users lock names as phrases.
     */
    private fun nameSpans(text: String, language: String): List<Pair<Int, Int>> {
        val spans = ArrayList<Pair<Int, Int>>()
        for (match in CAPITALIZED_WORD.findAll(text)) {
            val word = match.value
            val start = match.range.first
            val end = match.range.last + 1
            if (word == "I" || word.startsWith("I'") || word.startsWith("I’")) continue
            val isAcronym = word.length >= 2 && word.all { !it.isLetter() || it.isUpperCase() }
            val looksLikeName = when {
                isAcronym -> true
                language == "de" -> false
                isSentenceInitial(text, start) -> {
                    val common = words.isCommonWord(stripPossessive(word).lowercase(), language)
                    common == false
                }
                else -> true
            }
            if (!looksLikeName) continue
            val last = spans.lastOrNull()
            if (last != null && text.substring(last.second, start) == " ") {
                spans[spans.size - 1] = last.first to end // "Maria Lopez" is one name
            } else {
                spans += start to end
            }
        }
        return spans
    }

    private fun stripPossessive(word: String): String =
        word.removeSuffix("'s").removeSuffix("’s")

    private fun negationSpans(text: String, language: String): List<Pair<Int, Int>> =
        findNegations(text, language)

    companion object {
        private val URL = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"']*[^\s<>"'.,;:!?)\]]""")
        private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        private val MENTION = Regex("""(?<![\p{L}\p{N}_@])[@#][\p{L}\p{N}_]{2,}""")
        private val BARE_DOMAIN = Regex(
            """(?i)(?<![@\p{L}\p{N}.])[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|org|net|io|dev|app|ai|co|edu|gov|me|info|uk|de|fr|es|mx|ar)\b(?:/[^\s]*[^\s.,;:!?)])?""",
        )
        private const val CURRENCY = "[$€£¥₹]"
        private val AMOUNT_PREFIX = Regex("""$CURRENCY\s?\d+(?:[.,\s]\d{3})*(?:[.,]\d+)?(?:\s?(?:k|m|bn)\b)?""", RegexOption.IGNORE_CASE)
        private val AMOUNT_SUFFIX = Regex(
            """\b\d+(?:[.,\s]\d{3})*(?:[.,]\d+)?\s?(?:%|$CURRENCY|(?:usd|eur|gbp|dollars?|euros?|pounds?|bucks|dólares|dolares|pesos)\b)""",
            RegexOption.IGNORE_CASE,
        )
        private val TIME_AMPM = Regex("""(?i)\b\d{1,2}(?::\d{2})?\s?(?:am|pm|a\.m\.|p\.m\.)""")
        private val TIME_COLON = Regex("""\b\d{1,2}:\d{2}\b""")
        private val TIME_FRENCH = Regex("""\b\d{1,2}h\d{0,2}\b""")
        private val DATE_NUMERIC = Regex("""\b\d{1,4}[/.-]\d{1,2}(?:[/.-]\d{2,4})?\b""")
        private val ORDINAL_DAY = Regex("""(?i)\b\d{1,2}(?:st|nd|rd|th)\b""")
        private val NUMBER = Regex("""(?<![\p{L}\p{N}])\d+(?:[.,]\d+)*(?![\p{L}\p{N}])""")
        private val CAPITALIZED_WORD = Regex("""(?<![\p{L}\p{M}'’])\p{Lu}[\p{L}\p{M}'’-]*""")
        private val WORD = Regex("""[\p{L}\p{M}'’]+""")

        internal fun isWordBoundary(text: String, start: Int, end: Int): Boolean {
            val before = if (start == 0) ' ' else text[start - 1]
            val after = if (end >= text.length) ' ' else text[end]
            return !before.isLetterOrDigit() && !after.isLetterOrDigit()
        }

        internal fun isSentenceInitial(text: String, index: Int): Boolean {
            var i = index - 1
            while (i >= 0 && (text[i].isWhitespace() || text[i] in "\"'“‘«¿¡(")) {
                if (text[i] == '\n') return true
                i--
            }
            return i < 0 || text[i] in ".!?…"
        }

        /** Negation tokens in [text] for [language], as (start, end) ranges. */
        internal fun findNegations(text: String, language: String): List<Pair<Int, Int>> {
            val words = Lexicons.negationWords(language)
            if (words.isEmpty()) return emptyList()
            val result = ArrayList<Pair<Int, Int>>()
            for (match in WORD.findAll(text)) {
                val token = match.value.lowercase()
                val start = match.range.first
                val end = match.range.last + 1
                val isNegative = when {
                    token in words -> true
                    language == "en" && (token.endsWith("n't") || token.endsWith("n’t")) -> true
                    language == "fr" && (token.startsWith("n'") || token.startsWith("n’")) -> true
                    else -> false
                }
                if (isNegative) result += start to end
            }
            return result
        }
    }
}
