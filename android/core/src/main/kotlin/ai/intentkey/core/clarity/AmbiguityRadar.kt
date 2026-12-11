package ai.intentkey.core.clarity

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class FindingCategory {
    RELATIVE_DATE,
    AMBIGUOUS_TIME,
    AMBIGUOUS_NUMERIC_DATE,
    VAGUE_TIMING,
    IDIOM,
    REGIONAL_MEANING,
    UNCLEAR_REFERENCE,
    DOUBLE_NEGATIVE,
    SHOUTING,
    TONE_RISK,
    /** Reported by the online check; the explanation comes from the service. */
    OTHER,
}

/**
 * A phrase that may be read differently than intended. [clarifications] are optional replacements
 * the user can apply one at a time; the radar itself never edits text.
 */
data class ClarityFinding(
    val start: Int,
    val end: Int,
    val text: String,
    val category: FindingCategory,
    val clarifications: List<String> = emptyList(),
    /** Only for [FindingCategory.OTHER]: the service's explanation. */
    val explanation: String? = null,
)

/** Who will read the message: second-language readers get idiom warnings. */
data class Audience(val secondLanguageReader: Boolean = true)

/**
 * Ambiguity Radar, offline part: pattern checks for dates, times, idioms and tone that commonly cause
 * misreadings. Results are suggestions only. The online check (opt-in) adds model findings on top.
 */
object AmbiguityRadar {

    fun scan(text: String, language: String, today: LocalDate, audience: Audience = Audience()): List<ClarityFinding> {
        val findings = ArrayList<ClarityFinding>()
        fun add(range: IntRange, category: FindingCategory, clarifications: List<String> = emptyList()) {
            val start = range.first
            val end = range.last + 1
            if (findings.any { it.start < end && start < it.end }) return
            findings += ClarityFinding(start, end, text.substring(start, end), category, clarifications)
        }
        val locale = Locale.forLanguageTag(language)
        when (language) {
            "en" -> english(text, today, audience, locale, ::add)
            "es" -> spanish(text, today, locale, ::add)
            "fr" -> simple(text, FR_VAGUE, ::add)
            "de" -> simple(text, DE_VAGUE, ::add)
        }
        numericDates(text, locale, ::add)
        shouting(text, ::add)
        return findings.sortedBy { it.start }
    }

    private fun english(
        text: String,
        today: LocalDate,
        audience: Audience,
        locale: Locale,
        add: (IntRange, FindingCategory, List<String>) -> Unit,
    ) {
        Regex("""(?i)\b(next|this|coming)\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""").findAll(text).forEach { m ->
            val day = DayOfWeek.valueOf(m.groupValues[2].uppercase())
            val first = today.with(TemporalAdjusters.next(day))
            val options = listOf(first, first.plusWeeks(1)).map { formatDay(it, locale) }
            add(m.range, FindingCategory.RELATIVE_DATE, options)
        }
        Regex("""(?i)\b(this|next)\s+weekend\b""").findAll(text).forEach { m ->
            val saturday = today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY)).let { if (m.groupValues[1].lowercase() == "next" && today.dayOfWeek != DayOfWeek.SUNDAY) it.plusWeeks(1) else it }
            add(m.range, FindingCategory.RELATIVE_DATE, listOf("the weekend of ${formatDay(saturday, locale)}"))
        }
        Regex("""(?i)\b(?:at|by|around|before|after)\s+([1-9]|1[0-2])(?!\s*(?::\d|am\b|pm\b|a\.m\.|p\.m\.|o'clock|%|\d))""").findAll(text).forEach { m ->
            val hour = m.groupValues[1]
            val lead = m.value.substringBefore(hour)
            add(m.range, FindingCategory.AMBIGUOUS_TIME, listOf("${lead}$hour pm", "${lead}$hour am"))
        }
        val tomorrow = formatDay(today.plusDays(1), locale)
        Regex("""(?i)\b(asap|soon|later|in a bit|shortly|at some point|sometime|eod|end of day|eow)\b""").findAll(text).forEach { m ->
            add(m.range, FindingCategory.VAGUE_TIMING, listOf("today", "by $tomorrow"))
        }
        Regex("""(?i)\bbi-?weekly\b""").findAll(text).forEach { add(it.range, FindingCategory.REGIONAL_MEANING, listOf("every two weeks", "twice a week")) }
        Regex("""(?i)\bbi-?monthly\b""").findAll(text).forEach { add(it.range, FindingCategory.REGIONAL_MEANING, listOf("every two months", "twice a month")) }
        Regex("""(?i)\btable (?:this|it|that)\b""").findAll(text).forEach { add(it.range, FindingCategory.REGIONAL_MEANING, listOf("postpone this", "discuss this now")) }
        Regex("""(?i)\bmomentarily\b""").findAll(text).forEach { add(it.range, FindingCategory.REGIONAL_MEANING, listOf("in a moment", "briefly")) }
        if (audience.secondLanguageReader) {
            for ((idiom, plain) in EN_IDIOMS) {
                Regex("""(?i)\b${Regex.escape(idiom)}\b""").findAll(text).forEach { add(it.range, FindingCategory.IDIOM, listOf(plain)) }
            }
        }
        Regex("""(?i)\b(?:don't|do not|can't|cannot|won't|didn't|never)\b[^.!?]{0,30}\b(?:nothing|nobody|no one|none|nowhere)\b""").findAll(text).forEach {
            add(it.range, FindingCategory.DOUBLE_NEGATIVE, emptyList())
        }
        Regex("""^\s*(It|This|That)\b""").find(text)?.let { add(it.groups[1]!!.range, FindingCategory.UNCLEAR_REFERENCE, emptyList()) }
        Regex("""(?im)(?:^|[.!?]\s+)(great|fine|sure|whatever|ok|k)\s*\.(?=\s|$)""").findAll(text).forEach { m ->
            add(m.groups[1]!!.range, FindingCategory.TONE_RISK, emptyList())
        }
        Regex("""(?i)\bthanks a lot\b""").findAll(text).forEach { add(it.range, FindingCategory.TONE_RISK, listOf("thank you very much")) }
    }

    private fun spanish(text: String, today: LocalDate, locale: Locale, add: (IntRange, FindingCategory, List<String>) -> Unit) {
        Regex("""(?i)\bel próximo (lunes|martes|miércoles|jueves|viernes|sábado|domingo)\b""").findAll(text).forEach { m ->
            val day = ES_DAYS.getValue(m.groupValues[1].lowercase())
            val first = today.with(TemporalAdjusters.next(day))
            add(m.range, FindingCategory.RELATIVE_DATE, listOf(first, first.plusWeeks(1)).map { "el " + formatDay(it, locale) })
        }
        Regex("""(?i)\bmañana\b(?! por la)""").findAll(text).forEach { add(it.range, FindingCategory.REGIONAL_MEANING, listOf("mañana (${formatDay(today.plusDays(1), locale)})", "por la mañana")) }
        simple(text, ES_VAGUE, add)
    }

    private fun simple(text: String, vague: List<String>, add: (IntRange, FindingCategory, List<String>) -> Unit) {
        for (word in vague) Regex("""(?i)\b${Regex.escape(word)}\b""").findAll(text).forEach { add(it.range, FindingCategory.VAGUE_TIMING, emptyList()) }
    }

    private fun numericDates(text: String, locale: Locale, add: (IntRange, FindingCategory, List<String>) -> Unit) {
        Regex("""\b(\d{1,2})[/.](\d{1,2})(?:[/.](\d{2,4}))?\b""").findAll(text).forEach { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            if (a in 1..12 && b in 1..12 && a != b) {
                val months = (1..12).associateWith { java.time.Month.of(it).getDisplayName(TextStyle.FULL, locale) }
                add(m.range, FindingCategory.AMBIGUOUS_NUMERIC_DATE, listOf("$b ${months[a]}", "$a ${months[b]}"))
            }
        }
    }

    private fun shouting(text: String, add: (IntRange, FindingCategory, List<String>) -> Unit) {
        Regex("""\b(?:\p{Lu}{3,}\b[\s,!.]*){2,}""").findAll(text).forEach { m ->
            val value = m.value.trimEnd()
            add(m.range.first until m.range.first + value.length, FindingCategory.SHOUTING, listOf(value.lowercase().replaceFirstChar { it.titlecase() }))
        }
    }

    private fun formatDay(date: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("EEEE, MMMM d", locale).format(date).let { if (locale.language == "en") it else DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", locale).format(date) }

    private val EN_IDIOMS = listOf(
        "touch base" to "talk", "ballpark" to "rough estimate", "circle back" to "follow up",
        "piece of cake" to "easy", "on the same page" to "in agreement", "hit the ground running" to "start quickly",
        "out of pocket" to "unavailable", "bandwidth" to "time", "take it offline" to "discuss it separately",
        "heads up" to "advance notice", "no-brainer" to "easy decision", "low-hanging fruit" to "easy wins",
        "move the needle" to "make a difference", "loop in" to "include", "ping me" to "message me",
        "under the weather" to "unwell", "call it a day" to "stop for today", "drop the ball" to "make a mistake",
    )
    private val ES_DAYS = mapOf(
        "lunes" to DayOfWeek.MONDAY, "martes" to DayOfWeek.TUESDAY, "miércoles" to DayOfWeek.WEDNESDAY,
        "jueves" to DayOfWeek.THURSDAY, "viernes" to DayOfWeek.FRIDAY, "sábado" to DayOfWeek.SATURDAY, "domingo" to DayOfWeek.SUNDAY,
    )
    private val ES_VAGUE = listOf("luego", "ahorita", "en un rato", "más tarde")
    private val FR_VAGUE = listOf("tout à l'heure", "bientôt", "plus tard")
    private val DE_VAGUE = listOf("gleich", "bald", "später", "demnächst")
}
