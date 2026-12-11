package ai.intentkey.core.lock

/**
 * Small per-language word lists used by Meaning Lock. They cover the launch languages only and are
 * deliberately conservative: a missing word means a check is skipped, never that text is changed.
 */
internal object Lexicons {

    /** Words that make a sentence negative. Contractions ending in n't are handled separately. */
    private val negation: Map<String, Set<String>> = mapOf(
        "en" to setOf(
            "not", "no", "never", "none", "nobody", "nothing", "nowhere", "neither", "nor", "cannot",
            "without", "nope",
            // Contractions typed without the apostrophe.
            "dont", "cant", "wont", "didnt", "doesnt", "isnt", "arent", "wasnt", "werent", "havent", "hasnt",
            "hadnt", "couldnt", "wouldnt", "shouldnt", "aint", "mustnt", "neednt",
        ),
        "es" to setOf(
            "no", "nunca", "jamás", "jamas", "nadie", "nada", "ninguno", "ninguna", "ningún", "ningun",
            "ni", "tampoco", "sin",
        ),
        "fr" to setOf("ne", "n'", "n’", "pas", "jamais", "rien", "aucun", "aucune", "ni", "sans", "non", "nul", "nulle"),
        "de" to setOf(
            "nicht", "kein", "keine", "keinen", "keinem", "keiner", "keines", "nie", "niemals", "nichts",
            "niemand", "weder", "ohne", "nein",
        ),
    )

    private val weekdays: Map<String, List<List<String>>> = mapOf(
        "en" to listOf(
            listOf("monday"), listOf("tuesday"), listOf("wednesday"), listOf("thursday"),
            listOf("friday"), listOf("saturday"), listOf("sunday"),
        ),
        "es" to listOf(
            listOf("lunes"), listOf("martes"), listOf("miércoles", "miercoles"), listOf("jueves"),
            listOf("viernes"), listOf("sábado", "sabado"), listOf("domingo"),
        ),
        "fr" to listOf(
            listOf("lundi"), listOf("mardi"), listOf("mercredi"), listOf("jeudi"),
            listOf("vendredi"), listOf("samedi"), listOf("dimanche"),
        ),
        "de" to listOf(
            listOf("montag"), listOf("dienstag"), listOf("mittwoch"), listOf("donnerstag"),
            listOf("freitag"), listOf("samstag", "sonnabend"), listOf("sonntag"),
        ),
    )

    private val months: Map<String, List<List<String>>> = mapOf(
        "en" to listOf(
            listOf("january"), listOf("february"), listOf("march"), listOf("april"), listOf("may"),
            listOf("june"), listOf("july"), listOf("august"), listOf("september"), listOf("october"),
            listOf("november"), listOf("december"),
        ),
        "es" to listOf(
            listOf("enero"), listOf("febrero"), listOf("marzo"), listOf("abril"), listOf("mayo"),
            listOf("junio"), listOf("julio"), listOf("agosto"), listOf("septiembre", "setiembre"),
            listOf("octubre"), listOf("noviembre"), listOf("diciembre"),
        ),
        "fr" to listOf(
            listOf("janvier"), listOf("février", "fevrier"), listOf("mars"), listOf("avril"), listOf("mai"),
            listOf("juin"), listOf("juillet"), listOf("août", "aout"), listOf("septembre"),
            listOf("octobre"), listOf("novembre"), listOf("décembre", "decembre"),
        ),
        "de" to listOf(
            listOf("januar", "jänner"), listOf("februar"), listOf("märz", "maerz"), listOf("april"),
            listOf("mai"), listOf("juni"), listOf("juli"), listOf("august"), listOf("september"),
            listOf("oktober"), listOf("november"), listOf("dezember"),
        ),
    )

    private val relativeDays: Map<String, Map<String, String>> = mapOf(
        "en" to mapOf("today" to "today", "tomorrow" to "tomorrow", "yesterday" to "yesterday", "tonight" to "tonight"),
        "es" to mapOf("hoy" to "today", "mañana" to "tomorrow", "ayer" to "yesterday", "esta noche" to "tonight"),
        "fr" to mapOf(
            "aujourd'hui" to "today", "aujourd’hui" to "today", "demain" to "tomorrow", "hier" to "yesterday",
            "ce soir" to "tonight",
        ),
        "de" to mapOf("heute" to "today", "morgen" to "tomorrow", "gestern" to "yesterday", "heute abend" to "tonight"),
    )

    /** English month names that are also ordinary words and only count next to a number. */
    val ambiguousEnglishMonths = setOf("may", "march")

    fun negationWords(language: String): Set<String> = negation[language].orEmpty()

    /** Maps lower-case date words of [language] to a language-independent id such as `weekday:5`. */
    fun dateWords(language: String): Map<String, String> {
        val result = HashMap<String, String>()
        weekdays[language]?.forEachIndexed { index, forms -> forms.forEach { result[it] = "weekday:${index + 1}" } }
        months[language]?.forEachIndexed { index, forms -> forms.forEach { result[it] = "month:${index + 1}" } }
        relativeDays[language]?.forEach { (word, id) -> result[word] = "relative:$id" }
        return result
    }

    /** Languages whose month and weekday names are written lower-case. */
    val lowerCaseDateLanguages = setOf("es", "fr")
}
