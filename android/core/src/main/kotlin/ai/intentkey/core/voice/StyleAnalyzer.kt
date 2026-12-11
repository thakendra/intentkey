package ai.intentkey.core.voice

import ai.intentkey.core.action.VoiceTraits
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/** A named Personal Voice profile (Work, Friends, Support…). Stored only on the device. */
@Serializable
data class VoiceProfile(
    val id: String,
    val name: String,
    val traits: VoiceTraits = VoiceTraits.Neutral,
    /** Optional calibration samples. Never sent anywhere: only the derived traits are. */
    val samples: List<String> = emptyList(),
)

enum class Trait { FORMALITY, WARMTH, DIRECTNESS, BREVITY }

/** A phrase that pushes a text toward or away from a trait. */
data class StyleMarker(val start: Int, val end: Int, val phrase: String, val trait: Trait, val delta: Double)

data class StyleEstimate(
    /** Estimated traits on the same 0..4 scale as [VoiceTraits]. */
    val formality: Double,
    val warmth: Double,
    val directness: Double,
    val brevity: Double,
    val markers: List<StyleMarker>,
) {
    fun value(trait: Trait) = when (trait) {
        Trait.FORMALITY -> formality
        Trait.WARMTH -> warmth
        Trait.DIRECTNESS -> directness
        Trait.BREVITY -> brevity
    }

    fun rounded() = VoiceTraits(
        formality.roundToInt().coerceIn(0, 4),
        warmth.roundToInt().coerceIn(0, 4),
        directness.roundToInt().coerceIn(0, 4),
        brevity.roundToInt().coerceIn(0, 4),
    )
}

fun VoiceTraits.value(trait: Trait): Int = when (trait) {
    Trait.FORMALITY -> formality
    Trait.WARMTH -> warmth
    Trait.DIRECTNESS -> directness
    Trait.BREVITY -> brevity
}

/**
 * Estimates writing style from surface markers (greetings, contractions, hedges, emoji, sentence
 * length). It is a transparent heuristic, not a model: every point it gives is tied to a phrase the
 * user can see, which is what lets the Voice Continuity Mirror explain itself.
 */
object StyleAnalyzer {

    private class Rule(val pattern: Regex, val trait: Trait, val delta: Double)

    private fun words(vararg items: String, trait: Trait, delta: Double) =
        items.map { Rule(Regex("""(?i)(?<![\p{L}'’])${Regex.escape(it)}(?![\p{L}'’])"""), trait, delta) }

    private val englishRules: List<Rule> =
        words("dear", "regards", "sincerely", "kindly", "please find", "i would be grateful", "would you be able",
            "at your earliest convenience", "furthermore", "therefore", "i am writing", "hello", "good morning",
            trait = Trait.FORMALITY, delta = 0.6) +
            words("hey", "yeah", "yep", "nope", "gonna", "wanna", "gotta", "lol", "btw", "thx", "u", "ur", "cool",
                "awesome", "kinda", "sorta", "omg", "haha", "ok", "okay", "cheers", "hi",
                trait = Trait.FORMALITY, delta = -0.6) +
            words("thanks", "thank you", "appreciate", "hope", "glad", "happy", "love", "great", "wonderful",
                "sorry", "no worries", "take care", "have a great", "so much", "please",
                trait = Trait.WARMTH, delta = 0.5) +
            words("noted", "as stated", "per my last", "fine.", "whatever", "obviously", "as i said",
                trait = Trait.WARMTH, delta = -0.7) +
            words("maybe", "perhaps", "i think", "i guess", "just", "kind of", "sort of", "if possible",
                "would you mind", "no worries if not", "when you get a chance", "might", "possibly", "i was wondering",
                trait = Trait.DIRECTNESS, delta = -0.5) +
            words("need", "must", "now", "today", "by", "asap", "make sure", "do not", "don't forget",
                trait = Trait.DIRECTNESS, delta = 0.35)

    private val spanishRules: List<Rule> =
        words("estimado", "estimada", "atentamente", "cordialmente", "usted", "le agradecería",
            trait = Trait.FORMALITY, delta = 0.6) +
            words("hola", "oye", "porfa", "jaja", "vale", "tío", "che", trait = Trait.FORMALITY, delta = -0.5) +
            words("gracias", "un abrazo", "besos", "por favor", "ojalá", "me alegra", trait = Trait.WARMTH, delta = 0.5) +
            words("quizás", "tal vez", "creo que", "si es posible", "cuando puedas", trait = Trait.DIRECTNESS, delta = -0.5)

    private val contraction = Regex("""(?i)\b\p{L}+(?:'|’)(?:t|s|re|ve|ll|d|m)\b""")
    private val emoji = Regex("""[\x{1F300}-\x{1FAFF}\x{2600}-\x{27BF}]""")
    private val sentenceEnd = Regex("""[.!?…]+""")
    private val wordToken = Regex("""[\p{L}\p{N}'’]+""")

    fun estimate(text: String, language: String = "en"): StyleEstimate {
        val markers = ArrayList<StyleMarker>()
        val rules = when (language) {
            "es" -> spanishRules
            else -> englishRules
        }
        for (rule in rules) {
            rule.pattern.findAll(text).forEach {
                markers += StyleMarker(it.range.first, it.range.last + 1, it.value, rule.trait, rule.delta)
            }
        }
        if (language == "en") {
            contraction.findAll(text).forEach { markers += StyleMarker(it.range.first, it.range.last + 1, it.value, Trait.FORMALITY, -0.25) }
        }
        emoji.findAll(text).forEach {
            markers += StyleMarker(it.range.first, it.range.last + 1, it.value, Trait.FORMALITY, -0.4)
            markers += StyleMarker(it.range.first, it.range.last + 1, it.value, Trait.WARMTH, 0.4)
        }
        Regex("!").findAll(text).take(3).forEach {
            markers += StyleMarker(it.range.first, it.range.last + 1, "!", Trait.WARMTH, 0.25)
            markers += StyleMarker(it.range.first, it.range.last + 1, "!", Trait.FORMALITY, -0.2)
        }

        fun score(trait: Trait): Double {
            // Diminishing returns: the third "thanks" matters less than the first.
            val deltas = markers.filter { it.trait == trait }.map { it.delta }
            val positive = deltas.filter { it > 0 }.sortedDescending().mapIndexed { i, d -> d / (1 + i * 0.6) }.sum()
            val negative = deltas.filter { it < 0 }.sorted().mapIndexed { i, d -> d / (1 + i * 0.6) }.sum()
            return (2.0 + positive + negative).coerceIn(0.0, 4.0)
        }

        val wordCount = wordToken.findAll(text).count()
        val sentences = sentenceEnd.split(text).count { it.isNotBlank() }.coerceAtLeast(1)
        val perSentence = wordCount.toDouble() / sentences
        val brevity = when {
            wordCount == 0 -> 2.0
            perSentence <= 6 -> 4.0
            perSentence <= 10 -> 3.0
            perSentence <= 16 -> 2.0
            perSentence <= 24 -> 1.0
            else -> 0.0
        }
        return StyleEstimate(score(Trait.FORMALITY), score(Trait.WARMTH), score(Trait.DIRECTNESS), brevity, markers.sortedBy { it.start })
    }
}

/** A phrase in a rewrite that moved away from the user's voice. */
data class Drift(val phrase: String, val trait: Trait, val tooHigh: Boolean)

data class MirrorReport(
    /** "Sounds like you", 0–100. */
    val score: Int,
    /** Up to three phrases that drifted most, strongest first. */
    val drifts: List<Drift>,
    val estimate: StyleEstimate,
)

/**
 * Voice Continuity Mirror: compares a rewrite with the active Personal Voice profile and names the
 * phrases responsible for any drift, so the user can keep them or ask for a closer rewrite.
 */
object VoiceMirror {

    fun compare(profile: VoiceTraits, proposed: String, language: String, kept: Set<String> = emptySet()): MirrorReport {
        val estimate = StyleAnalyzer.estimate(proposed, language)
        val distances = Trait.entries.map { abs(estimate.value(it) - profile.value(it)) }
        val score = (100 - distances.average() / 4.0 * 100 * 1.6).roundToInt().coerceIn(0, 100)

        val drifts = ArrayList<Pair<Drift, Double>>()
        for (trait in Trait.entries) {
            if (trait == Trait.BREVITY) continue
            val gap = estimate.value(trait) - profile.value(trait)
            if (abs(gap) < 0.75) continue
            val tooHigh = gap > 0
            estimate.markers
                .filter { it.trait == trait && (it.delta > 0) == tooHigh && it.phrase.lowercase() !in kept && it.phrase.length > 1 }
                .forEach { drifts += Drift(it.phrase, trait, tooHigh) to abs(it.delta) }
        }
        val top = drifts.sortedByDescending { it.second }.map { it.first }.distinctBy { it.phrase.lowercase() }.take(3)
        return MirrorReport(score, top, estimate)
    }
}

/** Derives trait values from a few sample messages the user wrote. Samples stay on the device. */
object VoiceCalibration {
    fun fromSamples(samples: List<String>, language: String = "en"): VoiceTraits? {
        val usable = samples.map { it.trim() }.filter { it.length >= 8 }
        if (usable.isEmpty()) return null
        val estimates = usable.map { StyleAnalyzer.estimate(it, language) }
        fun avg(trait: Trait) = estimates.map { it.value(trait) }.average().roundToInt().coerceIn(0, 4)
        return VoiceTraits(avg(Trait.FORMALITY), avg(Trait.WARMTH), avg(Trait.DIRECTNESS), avg(Trait.BREVITY))
    }

    /** Warns before saving a sample that looks sensitive (numbers like card or ID numbers, emails, links). */
    fun looksSensitive(sample: String): Boolean =
        Regex("""\d{6,}|\b\d{3,4}[ -]\d{3,4}[ -]\d{3,4}|[\w.+-]+@[\w-]+\.\w+|https?://|password|passcode|pin\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(sample)
}
