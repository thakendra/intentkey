package ai.intentkey.core.shortcuts

import kotlinx.serialization.Serializable
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** A saved phrase. Local only; organization phrases arrive read-only through the org policy. */
@Serializable
data class Phrase(val id: String, val title: String, val text: String)

/** Typing [trigger] offers [expansion] in the suggestion strip; it is never expanded silently. */
@Serializable
data class Shortcut(val trigger: String, val expansion: String)

data class Expansion(val text: String, /** Cursor offset inside [text] from {cursor}, else end. */ val cursor: Int)

/**
 * Fills phrase variables: {date}, {time}, {day}, {tomorrow} and {cursor} (where the cursor lands).
 * Unknown variables are left as written.
 */
object PhraseExpander {

    fun expand(template: String, now: ZonedDateTime, locale: Locale): Expansion {
        val values = mapOf(
            "date" to DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(now),
            "time" to DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(now),
            "day" to now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, locale),
            "tomorrow" to DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(now.plusDays(1)),
        )
        var text = Regex("""\{(date|time|day|tomorrow)\}""").replace(template) { values.getValue(it.groupValues[1]) }
        val marker = text.indexOf("{cursor}")
        val cursor = if (marker >= 0) marker else -1
        text = text.replace("{cursor}", "")
        return Expansion(text, if (cursor >= 0) cursor else text.length)
    }

    fun matchShortcut(word: String, shortcuts: List<Shortcut>): Shortcut? =
        if (word.isEmpty()) null else shortcuts.firstOrNull { it.trigger.equals(word, ignoreCase = true) }

    /** Triggers must be one word so they can be matched as the word being typed. */
    fun isValidTrigger(trigger: String): Boolean = trigger.length in 2..24 && trigger.none { it.isWhitespace() }
}
