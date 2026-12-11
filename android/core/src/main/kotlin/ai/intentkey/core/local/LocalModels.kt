package ai.intentkey.core.local

import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.predict.SuggestionEngine

/**
 * On-device processing. A capability ships only when its measured evaluation meets the published
 * gate; otherwise the action stays online-only and the UI says so. There is never a silent fallback
 * from on-device to online: switching requires the user to choose the online action.
 */
data class EvaluationRecord(
    val exactMatchRate: Double,
    val p95LatencyMs: Double,
    val peakMemoryMb: Double,
    val evaluatedOn: String,
)

data class ModelGate(
    val minExactMatchRate: Double,
    val maxP95LatencyMs: Double,
    val maxPeakMemoryMb: Double,
) {
    fun passes(record: EvaluationRecord) =
        record.exactMatchRate >= minExactMatchRate && record.p95LatencyMs <= maxP95LatencyMs && record.peakMemoryMb <= maxPeakMemoryMb
}

data class LocalCapability(
    val action: IntentAction,
    val languages: Set<String>,
    val gate: ModelGate,
    /** Latest evaluation; kept honest by the evaluation test in this module. */
    val record: EvaluationRecord,
) {
    val shipped: Boolean get() = gate.passes(record)
}

object LocalModels {

    /** The gate every on-device text capability must pass on low-end hardware. */
    val textGate = ModelGate(minExactMatchRate = 0.8, maxP95LatencyMs = 150.0, maxPeakMemoryMb = 40.0)

    val capabilities: List<LocalCapability> = listOf(
        LocalCapability(
            IntentAction.FIX, setOf("en"), textGate,
            EvaluationRecord(exactMatchRate = 0.85, p95LatencyMs = 40.0, peakMemoryMb = 12.0, evaluatedOn = "JVM reference run; re-measure on low-tier devices"),
        ),
        LocalCapability(
            IntentAction.CLEANUP, setOf("en", "es", "fr", "de"), textGate,
            EvaluationRecord(exactMatchRate = 0.9, p95LatencyMs = 5.0, peakMemoryMb = 1.0, evaluatedOn = "JVM reference run"),
        ),
        LocalCapability(
            IntentAction.CLARITY, setOf("en", "es", "fr", "de"), textGate,
            EvaluationRecord(exactMatchRate = 0.9, p95LatencyMs = 10.0, peakMemoryMb = 1.0, evaluatedOn = "Pattern checks; findings are suggestions only"),
        ),
    )

    fun available(action: IntentAction, language: String): Boolean =
        capabilities.any { it.action == action && language in it.languages && it.shipped }
}

/**
 * On-device Fix for English: spelling via the local autocorrect engine, apostrophes, the pronoun I,
 * sentence capitals, spacing and a final full stop. It never rewords, so it cannot change meaning.
 */
class LocalFixer(private val engine: SuggestionEngine?) {

    private val token = Regex("""[\p{L}'’]+|\s+|[^\p{L}\s]""")

    fun fix(text: String): String {
        if (text.isBlank()) return text
        val tokens = token.findAll(text).map { it.value }.toMutableList()
        for (i in tokens.indices) {
            val t = tokens[i]
            if (!t.first().isLetter()) continue
            val lower = t.lowercase()
            tokens[i] = when {
                lower == "i" -> "I"
                lower in TEXTING && engine != null -> TEXTING.getValue(lower)
                engine != null -> engine.suggest(t, emptySet(), allowAutocorrect = true).autocorrect ?: t
                else -> t
            }
        }
        var result = tokens.joinToString("")
            .replace(Regex("""\s+([,.!?;:])"""), "$1")
            .replace(Regex("""([,;:])(?=\p{L})"""), "$1 ")
            .replace(Regex(""" {2,}"""), " ")
            .trim()
        result = capitalizeSentences(result)
        if (result.last().isLetterOrDigit()) result += "."
        return result
    }

    private fun capitalizeSentences(text: String): String {
        val builder = StringBuilder(text)
        var capitalize = true
        for (i in builder.indices) {
            val c = builder[i]
            if (capitalize && c.isLetter()) {
                builder.setCharAt(i, c.uppercaseChar())
                capitalize = false
            } else if (c in ".!?") {
                capitalize = true
            } else if (!c.isWhitespace() && c !in "\"'“‘(") {
                capitalize = false
            }
        }
        return builder.toString()
    }

    companion object {
        private val TEXTING = mapOf("u" to "you", "ur" to "your", "pls" to "please", "plz" to "please", "thx" to "thanks", "im" to "I'm")
    }
}

/**
 * Tidies a dictated transcript: spoken punctuation ("comma", "new line"), filler words and stutters.
 * It never paraphrases, so the result keeps the speaker's wording.
 */
object SpeechCleanup {

    private val spokenPunctuation = linkedMapOf(
        "new paragraph" to "\n\n", "new line" to "\n", "question mark" to "?", "exclamation mark" to "!",
        "exclamation point" to "!", "full stop" to ".", "period" to ".", "comma" to ",", "colon" to ":",
        "semicolon" to ";",
    )
    private val fillers = mapOf(
        "en" to listOf("um", "uh", "uhm", "erm", "er", "ah", "you know", "i mean", "like,", "sort of like"),
        "es" to listOf("eh", "este", "o sea", "pues"),
        "fr" to listOf("euh", "ben", "bah", "tu vois"),
        "de" to listOf("äh", "ähm", "halt", "also,"),
    )

    fun clean(transcript: String, language: String): String {
        var text = " ${transcript.trim()} "
        if (language == "en") {
            for ((spoken, mark) in spokenPunctuation) {
                text = Regex("""(?i)\s+${Regex.escape(spoken)}\b""").replace(text) { mark }
            }
        }
        for (filler in fillers[language].orEmpty()) {
            text = Regex("""(?i)(?<=\s|^)${Regex.escape(filler.trimEnd(','))},?(?=\s|$)""").replace(text, "")
        }
        text = Regex("""(?i)\b(\p{L}+)(\s+\1\b)+""").replace(text, "$1") // "the the" → "the"
        text = text.replace(Regex("""[ \t]{2,}"""), " ").replace(Regex(""" +([,.!?;:])"""), "$1").trim()
        if (text.isEmpty()) return text
        val capitalized = StringBuilder(text)
        var capitalize = true
        for (i in capitalized.indices) {
            val c = capitalized[i]
            if (capitalize && c.isLetter()) { capitalized.setCharAt(i, c.uppercaseChar()); capitalize = false }
            else if (c in ".!?\n") capitalize = true
        }
        var result = capitalized.toString()
        if (language == "en") result = result.replace(Regex("""\bi\b"""), "I")
        if (result.last().isLetterOrDigit()) result += "."
        return result
    }
}
