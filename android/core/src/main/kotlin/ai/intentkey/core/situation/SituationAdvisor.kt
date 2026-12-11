package ai.intentkey.core.situation

import ai.intentkey.core.action.IntentAction

enum class SituationReason { TYPOS, LONG, HEDGING, SHARP_TONE, LONG_SENTENCES, CASUAL_IN_FORMAL_FIELD, AMBIGUOUS_TIMING }

data class SuggestedAction(val action: IntentAction, val reason: SituationReason)

/** What the advisor may look at: shape of the draft only, never the app's other content. */
data class DraftSignals(
    val text: String,
    /** Words not in the local dictionary, when one is loaded for the language. */
    val unknownWords: Int? = null,
    /** True for email subject/body fields, from the field's own metadata. */
    val formalField: Boolean = false,
)

/**
 * Situation-aware action chips: picks at most two actions worth surfacing first, from the draft's
 * length, punctuation and spelling. Suggestions reorder the toolbar; they never run anything.
 */
object SituationAdvisor {

    private val hedges = Regex("""(?i)\b(maybe|perhaps|i think|i guess|just|kind of|sort of|if possible|would you mind|i was wondering|no worries if not)\b""")
    private val slang = Regex("""(?i)\b(hey|yeah|gonna|wanna|lol|btw|thx|u|ur|ok)\b""")
    private val vague = Regex("""(?i)\b(asap|soon|later|next (monday|tuesday|wednesday|thursday|friday|saturday|sunday)|at [1-9]\b(?!\s*(am|pm|:)))""")

    fun suggest(signals: DraftSignals): List<SuggestedAction> {
        val text = signals.text.trim()
        if (text.length < 3) return emptyList()
        val words = text.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val sentences = text.split(Regex("""[.!?…]+""")).filter { it.isNotBlank() }
        val result = ArrayList<SuggestedAction>()

        val lowercaseStart = text.first().isLowerCase()
        val missingEnd = words.size >= 4 && text.last().isLetterOrDigit()
        if ((signals.unknownWords ?: 0) > 0 || lowercaseStart || missingEnd || Regex("""\bi\b""").containsMatchIn(text)) {
            result += SuggestedAction(IntentAction.FIX, SituationReason.TYPOS)
        }
        if (words.size > 60) result += SuggestedAction(IntentAction.SHORTEN, SituationReason.LONG)
        if (sentences.isNotEmpty() && words.size / sentences.size > 28) result += SuggestedAction(IntentAction.CLARIFY, SituationReason.LONG_SENTENCES)
        val shouting = words.count { it.length >= 3 && it.all { c -> !c.isLetter() || c.isUpperCase() } && it.any(Char::isLetter) } >= 2
        if (shouting || text.contains("!!") || (words.size <= 4 && text.endsWith(".") && !text.contains("thank", ignoreCase = true))) {
            result += SuggestedAction(IntentAction.WARMER, SituationReason.SHARP_TONE)
        }
        if (hedges.findAll(text).count() >= 2) result += SuggestedAction(IntentAction.DIRECT, SituationReason.HEDGING)
        if (signals.formalField && slang.containsMatchIn(text)) result += SuggestedAction(IntentAction.FORMAL, SituationReason.CASUAL_IN_FORMAL_FIELD)
        if (vague.containsMatchIn(text)) result += SuggestedAction(IntentAction.CLARITY, SituationReason.AMBIGUOUS_TIMING)
        return result.distinctBy { it.action }.take(2)
    }

    /** Toolbar order with suggestions first, keeping the user's order otherwise. */
    fun reorder(order: List<IntentAction>, suggestions: List<SuggestedAction>): List<IntentAction> {
        val first = suggestions.map { it.action }.filter { it in order }
        return first + order.filter { it !in first }
    }
}
