package ai.intentkey.core.voice

import ai.intentkey.core.action.VoiceTraits

/**
 * Builds the example message shown while a user adjusts Personal Voice traits. Purely local and
 * template-based: it illustrates the controls, it is not a model output.
 */
object VoiceExamples {

    fun runningLate(traits: VoiceTraits): String {
        val formal = traits.formality >= 3
        val casual = traits.formality <= 1
        val warm = traits.warmth >= 3
        val cool = traits.warmth <= 1
        val direct = traits.directness >= 3
        val gentle = traits.directness <= 1
        val brief = traits.brevity >= 3
        val detailed = traits.brevity <= 1

        val parts = ArrayList<String>()
        when {
            formal -> parts += "Hello,"
            warm && casual -> parts += "Hey!"
            warm -> parts += "Hi!"
        }
        val apology = when {
            direct || cool -> null
            formal -> "My apologies,"
            warm -> "So sorry,"
            else -> "Sorry,"
        }
        val core = when {
            brief && !formal -> "running 10 min late."
            formal -> "I am running approximately ten minutes late."
            else -> "I'm running about 10 minutes late."
        }
        parts += listOfNotNull(apology, core).joinToString(" ")
        if (detailed) {
            parts += if (gentle) {
                "Traffic is a little heavier than I expected, so it might take slightly longer."
            } else {
                "Traffic is heavier than expected."
            }
        }
        when {
            warm && formal -> parts += "Thank you for your patience."
            warm -> parts += "Thanks for waiting!"
            direct -> parts += "Start without me."
        }
        return parts.joinToString(" ").let(::capitalizeSentences)
    }

    private fun capitalizeSentences(text: String): String {
        val builder = StringBuilder(text.length)
        var capitalizeNext = true
        for (ch in text) {
            if (capitalizeNext && ch.isLetter()) {
                builder.append(ch.uppercaseChar())
                capitalizeNext = false
            } else {
                builder.append(ch)
            }
            if (ch == '.' || ch == '!' || ch == '?') capitalizeNext = true
        }
        return builder.toString()
    }
}
