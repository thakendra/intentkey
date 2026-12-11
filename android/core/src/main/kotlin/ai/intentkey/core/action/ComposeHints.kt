package ai.intentkey.core.action

/** Local guesses for Write for me, so the first draft is usually the right kind without a tap. */
object ComposeHints {
    private val EMAIL_APPS = setOf("com.google.android.gm", "com.microsoft.office.outlook", "com.yahoo.mobile.client.android.mail", "ch.protonmail.android")

    /** First match wins: specific documents, then an explicit email, then the general kinds. */
    private val KEYWORDS: List<Pair<ComposeKind, Regex>> = listOf(
        ComposeKind.LEAVE to Regex("""\b(leave|chutti|chhutti|bida|bidaa)\b|बिदा|छुट्टी|ছুটি|چھٹی""", RegexOption.IGNORE_CASE),
        ComposeKind.APPLICATION to Regex("""\b(application|nibedan|nivedan|request letter)\b|निवेदन|आवेदन|আবেদন|درخواست""", RegexOption.IGNORE_CASE),
        ComposeKind.FOLLOW_UP to Regex("""\bfollow[- ]?up\b""", RegexOption.IGNORE_CASE),
        ComposeKind.EMAIL to Regex("""\b(e-?mail|mail)\b|इमेल""", RegexOption.IGNORE_CASE),
        ComposeKind.QUOTATION to Regex("""\b(quotation|quote|price list|rate list)\b|कोटेसन|दररेट""", RegexOption.IGNORE_CASE),
        ComposeKind.APOLOGY to Regex("""\b(sorry|apolog\w*|maaf|maf|kshama)\b|माफ|क्षमा|মাফ|معاف""", RegexOption.IGNORE_CASE),
        ComposeKind.THANKS to Regex("""\b(thank\w*|dhanyabad|dhanyavaad|shukriya)\b|धन्यवाद|शुक्रिया|ধন্যবাদ|شکریہ""", RegexOption.IGNORE_CASE),
    )

    fun guessKind(instruction: String, packageName: String): ComposeKind =
        KEYWORDS.firstOrNull { (_, pattern) -> pattern.containsMatchIn(instruction) }?.first
            ?: if (packageName in EMAIL_APPS) ComposeKind.EMAIL else ComposeKind.MESSAGE

    /** The language's own script, for the script chips in Reply and Write for me. */
    fun nativeScript(language: String): String? = when (language) {
        "ne", "hi", "mr" -> "Deva"
        "bn" -> "Beng"
        "ur" -> "Arab"
        else -> null
    }
}
