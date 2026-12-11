package ai.intentkey.core.lang

/** Capabilities published separately in the language support matrix (spec section 8). */
enum class Capability { LAYOUT, SUGGESTIONS, AUTOCORRECT, REWRITE, TRANSLATION, DICTATION, ON_DEVICE }

enum class SupportLevel {
    SUPPORTED,
    /** Available, with quality still under native-speaker evaluation. */
    BETA,
    NOT_AVAILABLE,
}

data class LanguageInfo(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val rtl: Boolean,
    val support: Map<Capability, SupportLevel>,
    /** Known limitations shown next to the matrix. */
    val limitations: List<String> = emptyList(),
) {
    fun level(capability: Capability): SupportLevel = support[capability] ?: SupportLevel.NOT_AVAILABLE
    fun has(capability: Capability): Boolean = level(capability) != SupportLevel.NOT_AVAILABLE
}

/**
 * The deliberately small launch set. Online capabilities stay BETA until each language and pair
 * passes the semantic-preservation thresholds; the server's /v1/config is authoritative at runtime.
 */
object LanguageCatalog {

    val all: List<LanguageInfo> = listOf(
        LanguageInfo(
            code = "en",
            englishName = "English",
            nativeName = "English",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.SUGGESTIONS to SupportLevel.SUPPORTED,
                Capability.AUTOCORRECT to SupportLevel.SUPPORTED,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.TRANSLATION to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
                Capability.ON_DEVICE to SupportLevel.SUPPORTED,
            ),
            limitations = listOf(
                "Suggestions use a general word list; there is no next-word prediction yet.",
                "On-device: Fix, speech clean-up and the clarity check. Other actions need online processing.",
                "Dictation uses your device's speech recognition service.",
            ),
        ),
        LanguageInfo(
            code = "es",
            englishName = "Spanish",
            nativeName = "Español",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.TRANSLATION to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
                Capability.ON_DEVICE to SupportLevel.BETA,
            ),
            limitations = listOf(
                "No local suggestions or autocorrect yet.",
                "Regional variants are chosen with the cultural register, not detected.",
                "On-device: speech clean-up and the clarity check only.",
            ),
        ),
        LanguageInfo(
            code = "fr",
            englishName = "French",
            nativeName = "Français",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
                Capability.ON_DEVICE to SupportLevel.BETA,
            ),
            limitations = listOf("No local suggestions or autocorrect yet.", "Translation with English is a preview, not yet evaluated."),
        ),
        LanguageInfo(
            code = "de",
            englishName = "German",
            nativeName = "Deutsch",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
                Capability.ON_DEVICE to SupportLevel.BETA,
            ),
            limitations = listOf(
                "No local suggestions or autocorrect yet.",
                "Meaning Lock does not detect names automatically; pin them as anchors or locked phrases.",
                "Translation with English is a preview, not yet evaluated.",
            ),
        ),
        LanguageInfo(
            code = "ne",
            englishName = "Nepali",
            nativeName = "नेपाली",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.SUGGESTIONS to SupportLevel.BETA,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.TRANSLATION to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
                Capability.ON_DEVICE to SupportLevel.BETA,
            ),
            limitations = listOf(
                "Type in Roman letters; words turn into Devanagari as you type (\"kasto cha\" → \"कस्तो छ\"). English words like \"meeting\" stay as typed.",
                "Devanagari suggestions use phonetic rules and a list of common words; there is no full Nepali dictionary yet.",
                "Rewrite, Smart Reply and translation with English are previews, not yet reviewed by native speakers.",
            ),
        ),
        LanguageInfo(
            code = "hi",
            englishName = "Hindi",
            nativeName = "हिन्दी",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.SUGGESTIONS to SupportLevel.BETA,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
            ),
            limitations = listOf(
                "Type in Roman letters (Hinglish); words turn into Devanagari as you type (\"kya haal hai\" → \"क्या हाल है\"). English words stay as typed.",
                "Script suggestions use phonetic rules and a list of common words; there is no full dictionary yet.",
                "Rewrite, Smart Reply and translation with English are previews, not yet reviewed by native speakers.",
            ),
        ),
        LanguageInfo(
            code = "bn",
            englishName = "Bengali",
            nativeName = "বাংলা",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.SUGGESTIONS to SupportLevel.BETA,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
            ),
            limitations = listOf(
                "Type in Roman letters; words turn into Bengali script as you type (\"kemon acho\" → \"কেমন আছো\"). English words stay as typed.",
                "Script suggestions use phonetic rules and a list of common words; there is no full dictionary yet.",
                "Rewrite and Smart Reply are previews, not yet reviewed by native speakers.",
            ),
        ),
        LanguageInfo(
            code = "ur",
            englishName = "Urdu",
            nativeName = "اردو",
            rtl = false,
            support = mapOf(
                Capability.LAYOUT to SupportLevel.SUPPORTED,
                Capability.SUGGESTIONS to SupportLevel.BETA,
                Capability.REWRITE to SupportLevel.BETA,
                Capability.DICTATION to SupportLevel.BETA,
            ),
            limitations = listOf(
                "Type in Roman Urdu; words turn into Urdu script as you type (\"kya haal hai\" → \"کیا حال ہے\"). English words stay as typed.",
                "Script suggestions use phonetic rules and a list of common words; there is no full dictionary yet.",
                "Short vowels and letters with the same sound (س ص ث) can't always be guessed from Roman letters; pick the right spelling in the suggestions and IntentKey remembers it.",
            ),
        ),
        LanguageInfo(
            code = "ar",
            englishName = "Arabic",
            nativeName = "العربية",
            rtl = true,
            support = mapOf(Capability.LAYOUT to SupportLevel.BETA),
            limitations = listOf(
                "Keyboard layout only. Layout review by native speakers is pending.",
                "No suggestions, rewrite or translation yet.",
            ),
        ),
    )

    /** Directed translation pairs available at launch. */
    val translationPairs: Set<Pair<String, String>> = setOf("en" to "es", "es" to "en")

    /**
     * Pairs that work but have not passed native-speaker evaluation. Hidden unless the user turns on
     * preview languages, and always labelled as previews.
     */
    val previewPairs: Set<Pair<String, String>> = setOf("en" to "fr", "fr" to "en", "en" to "de", "de" to "en", "en" to "ne", "ne" to "en", "en" to "hi", "hi" to "en", "ne" to "hi", "hi" to "ne")

    fun byCode(code: String): LanguageInfo? = all.firstOrNull { it.code == code }

    fun require(code: String): LanguageInfo = byCode(code) ?: all.first()

    fun targetsFor(source: String): List<String> =
        translationPairs.filter { it.first == source }.map { it.second }

    fun supportsPair(source: String, target: String): Boolean = (source to target) in translationPairs
}
