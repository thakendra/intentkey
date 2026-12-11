package ai.intentkey.core.action

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** User-invoked edits. Each produces a preview; nothing changes in the field until Insert. */
@Serializable
enum class IntentAction(
    val wireId: String,
    val isTranslation: Boolean = false,
    /** Shown on the configurable toolbar. Tone presets and speech clean-up are reached elsewhere. */
    val inToolbar: Boolean = true,
    /** False for checks that report findings instead of proposing new text. */
    val producesText: Boolean = true,
) {
    @SerialName("fix") FIX("fix"),
    @SerialName("clarify") CLARIFY("clarify"),
    @SerialName("shorten") SHORTEN("shorten"),
    @SerialName("warmer") WARMER("warmer"),
    @SerialName("direct") DIRECT("direct"),
    @SerialName("formal") FORMAL("formal"),
    @SerialName("simplify") SIMPLIFY("simplify"),
    @SerialName("translate") TRANSLATE("translate", isTranslation = true),
    /** Ambiguity Radar: flags phrases that may be misread. Never rewrites. */
    @SerialName("clarity") CLARITY("clarity", producesText = false),
    /** A saved tone preset (user or organization) applied as a rewrite. */
    @SerialName("tone") TONE("tone", inToolbar = false),
    /** Tidies a dictated transcript: fillers, spoken punctuation. Never changes intent. */
    @SerialName("cleanup") CLEANUP("cleanup", inToolbar = false),
    /** Romanized words → native script with context ("kasto cha" → "कस्तो छ"). Same words, same meaning. */
    @SerialName("transliterate") TRANSLITERATE("transliterate", inToolbar = false),
    ;

    companion object {
        /** Toolbar order for new installs: four visible actions, the rest under More. */
        val defaultOrder: List<IntentAction> =
            listOf(FIX, SHORTEN, WARMER, TRANSLATE, CLARIFY, DIRECT, FORMAL, SIMPLIFY, CLARITY)
        const val VISIBLE_IN_TOOLBAR = 4

        fun fromWireId(id: String): IntentAction? = entries.firstOrNull { it.wireId == id }

        /** Parses a stored order, keeping unknown ids out and appending actions added in later versions. */
        fun parseOrder(stored: String?): List<IntentAction> {
            val parsed = stored.orEmpty().split(',').mapNotNull { fromWireId(it.trim()) }.filter { it.inToolbar }.distinct()
            return parsed + defaultOrder.filter { it !in parsed }
        }

        fun serializeOrder(order: List<IntentAction>): String = order.joinToString(",") { it.wireId }
    }
}
