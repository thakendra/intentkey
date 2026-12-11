package ai.intentkey.core.register

/**
 * Cultural Register Dial: politeness, directness and address conventions per language, offered as
 * explicit choices instead of being guessed. The server holds the matching instructions; the client
 * catalog decides what to show. Registers for a language only appear when that language supports
 * rewrite or translation.
 */
data class CulturalRegister(
    val id: String,
    val language: String,
    val label: String,
    val description: String,
)

object CulturalRegisters {

    val all: List<CulturalRegister> = listOf(
        CulturalRegister("en.casual", "en", "Casual", "Relaxed, friendly, contractions welcome."),
        CulturalRegister("en.business", "en", "Business", "Polite and professional without stiffness."),
        CulturalRegister("en.uk", "en", "British", "Understated and indirect; softened requests."),
        CulturalRegister("en.us_direct", "en", "US direct", "Clear and upfront; the request comes first."),
        CulturalRegister("es.tu", "es", "Tú", "Informal address, for friends and peers."),
        CulturalRegister("es.usted", "es", "Usted", "Formal address, for clients, elders and officials."),
        CulturalRegister("es.latam_warm", "es", "Latin American warmth", "Warm openings and closings, softer requests."),
        CulturalRegister("es.peninsular", "es", "Spain, neutral", "Peninsular vocabulary, direct but courteous."),
        CulturalRegister("fr.tu", "fr", "Tu", "Informal address."),
        CulturalRegister("fr.vous", "fr", "Vous", "Polite address for most professional contexts."),
        CulturalRegister("fr.vous_soutenu", "fr", "Vous, formal", "Formal correspondence conventions."),
        CulturalRegister("de.du", "de", "Du", "Informal address."),
        CulturalRegister("de.sie", "de", "Sie", "Polite address for most professional contexts."),
        CulturalRegister("de.sie_business", "de", "Sie, business", "Formal business correspondence conventions."),
        CulturalRegister("ne.hajur", "ne", "Hajur", "Most respectful, for elders, officials and customers."),
        CulturalRegister("ne.tapai", "ne", "Tapai", "Polite, for colleagues and people you respect."),
        CulturalRegister("ne.timi", "ne", "Timi", "Casual, between friends."),
        CulturalRegister("hi.aap", "hi", "Aap", "Respectful, for elders, customers and people you don’t know well."),
        CulturalRegister("hi.tum", "hi", "Tum", "Familiar, between friends and family."),
        CulturalRegister("bn.apni", "bn", "Apni", "Respectful, for elders, customers and people you don’t know well."),
        CulturalRegister("bn.tumi", "bn", "Tumi", "Familiar, between friends and family."),
        CulturalRegister("ur.aap", "ur", "Aap", "Respectful, for elders, customers and people you don’t know well."),
        CulturalRegister("ur.tum", "ur", "Tum", "Familiar, between friends and family."),
        CulturalRegister("ja.plain", "ja", "Plain form", "Casual speech between close peers."),
        CulturalRegister("ja.teineigo", "ja", "Teineigo", "Standard polite form (desu/masu)."),
        CulturalRegister("ja.keigo", "ja", "Keigo", "Honorific and humble forms for customers and superiors."),
    )

    fun byId(id: String?): CulturalRegister? = all.firstOrNull { it.id == id }

    /** Registers for [language] that make sense when IntentKey supports that language online. */
    fun forLanguage(language: String, supportedLanguages: Collection<String>): List<CulturalRegister> =
        if (language in supportedLanguages) all.filter { it.language == language } else emptyList()
}
