package ai.intentkey.core.lang

/**
 * Phonetic rules shared by Nepali, Hindi and Bengali: Roman letters → Devanagari phonemes, then the
 * language's script. Romanized spelling isn't standardized, so ambiguous letters (त/ट, द/ड, न/ण,
 * short or long i and u) give ranked alternatives, searched with a small beam.
 *
 * Capital letters inside a word mark retroflex sounds, as in common romanization schemes: T ट,
 * Th ठ, D ड, Dh ढ, N ण, Sh ष.
 */
abstract class BrahmicTransliterator(memory: Map<String, String>) : RomanTransliterator(memory) {
    override val fullStop = "।"

    /**
     * Nepali writes a virama between typed consonants ("garna" गर्न). Hindi and Bengali usually keep
     * the inherent vowel ("karna" करना) and join only the usual conjuncts (क्या, दोस्त, बन्धु).
     */
    protected open val viramaAlways: Boolean = true
    /** Nepali verb endings -cha/-chu/-chau are written with छ ("garcha" गर्छ). */
    protected open val chhaEndings: Boolean = false
    /** A final "ai": Nepali "dai" दाइ (ā + i); Hindi "hai" है. */
    protected open val finalAiIsDiphthong: Boolean = false
    /** A final "a" after two consonants: Nepali "garna" गर्न keeps it short; Hindi "kya" क्या makes it ā. */
    protected open val finalAAfterClusterIsLong: Boolean = false
    /** Bengali: "a" is usually া ("ami" আমি) and "o" often the inherent vowel ("kemon" কেমন). */
    protected open val bengaliVowels: Boolean = false
    /** Letters a language writes with a nukta (Hindi f फ़, z ज़). */
    protected open val extraLetters: Map<Char, String> = emptyMap()

    /** Language-specific spelling folds applied before the rules (x → chh in Nepali, v → bh in Bengali). */
    protected abstract fun fold(word: String): String

    /** The language's script from the Devanagari the rules build; Devanagari languages return it as is. */
    protected open fun toScript(devanagari: String): String = devanagari

    override fun ruleCandidates(word: String, limit: Int): List<String> {
        val units = tokenize(prepare(word))
        if (units.isEmpty()) return emptyList()
        // Beam search over options, cheapest total rank first.
        var beam = listOf(emptyList<Ph>() to 0)
        for (unit in units) {
            beam = beam.flatMap { (seq, cost) -> unit.options.mapIndexed { i, opt -> (seq + opt) to (cost + i) } }
                .sortedBy { it.second }
                .take(limit * 3)
        }
        val out = LinkedHashSet<String>()
        beam.forEach { out += toScript(assemble(it.first, joinAll = viramaAlways)) }
        // Where conjuncts are optional, the fully joined spelling is offered after the usual one.
        if (!viramaAlways) beam.forEach { out += toScript(assemble(it.first, joinAll = true)) }
        return out.take(limit)
    }

    private sealed interface Ph {
        data class C(val letter: String) : Ph
        data class V(val key: String) : Ph
        data object Anusvara : Ph
    }

    /** One stretch of input and its ranked readings (each a sequence of phonemes). */
    private class Unit(val options: List<List<Ph>>) {
        fun isConsonant() = options.first().singleOrNull() is Ph.C
    }

    /** Lowercases everything except retroflex markers inside the word, and folds spelling variants. */
    private fun prepare(word: String): String {
        val first = word.first().lowercaseChar()
        val rest = word.drop(1).map { if (it in "TDNS") it else it.lowercaseChar() }.joinToString("")
        return fold(first + rest)
            .replace("ee", "ii")
            .replace("oo", "uu")
            .replace("ou", "au")
            .replace("chh", "\u0001") // placeholder so "ch" rules don't split it
    }

    private fun tokenize(s: String): List<Unit> {
        val units = ArrayList<Unit>()
        var i = 0
        fun at(prefix: String) = s.startsWith(prefix, i)
        val afterConsonant = { units.lastOrNull()?.isConsonant() == true }
        while (i < s.length) {
            val end = s.length
            val tail = s.length - i
            when {
                // Consonants, longest first.
                at("\u0001") -> { units += c("छ"); i += 1 }
                at("ksh") -> { units += c("क्ष"); i += 3 }
                at("gy") && i + 2 < end && s[i + 2] == 'a' -> { units += Unit(listOf(listOf(Ph.C("ज्ञ")), listOf(Ph.C("ग"), Ph.C("य")))); i += 2 }
                at("ch") -> {
                    units += Unit(if (chhaEndings && chhaEnding(s, i)) listOf(listOf(Ph.C("छ")), listOf(Ph.C("च"))) else listOf(listOf(Ph.C("च")), listOf(Ph.C("छ"))))
                    i += 2
                }
                // Bengali "bangla" বাংলা, "rong" রং: ng before a consonant or at the end is anusvara.
                bengaliVowels && at("ng") && (i + 2 == end || s[i + 2] !in VOWEL_LETTERS) && units.isNotEmpty() -> {
                    units += Unit(listOf(listOf(Ph.Anusvara), listOf(Ph.C("ङ"), Ph.C("ग"))))
                    i += 2
                }
                at("Th") -> { units += c("ठ"); i += 2 }
                at("Dh") -> { units += c("ढ"); i += 2 }
                at("Sh") -> { units += c("ष"); i += 2 }
                at("th") -> { units += alt("थ", "ठ"); i += 2 }
                at("dh") -> { units += alt("ध", "ढ"); i += 2 }
                at("sh") -> { units += alt("श", "ष"); i += 2 }
                at("kh") -> { units += c("ख"); i += 2 }
                at("gh") -> { units += c("घ"); i += 2 }
                at("jh") -> { units += c("झ"); i += 2 }
                at("ph") -> { units += c("फ"); i += 2 }
                at("bh") -> { units += c("भ"); i += 2 }
                at("T") -> { units += c("ट"); i += 1 }
                at("D") -> { units += c("ड"); i += 1 }
                at("N") -> { units += c("ण"); i += 1 }
                at("S") -> { units += c("स"); i += 1 }
                // Vowels, longest first.
                at("aa") -> { units += v("aa"); i += 2 }
                at("ai") -> {
                    val ai = listOf(Ph.V("ai"))
                    val aai = listOf(Ph.V("aa"), Ph.V("i"))
                    val aaii = listOf(Ph.V("aa"), Ph.V("ii"))
                    units += Unit(
                        when {
                            tail != 2 -> listOf(ai, aai)
                            finalAiIsDiphthong -> listOf(ai, aai)
                            // "dai", "bhai": usually ā + i at the end of a word.
                            else -> listOf(aai, aaii, ai)
                        },
                    )
                    i += 2
                }
                at("au") -> { units += Unit(listOf(listOf(Ph.V("au")), listOf(Ph.V("aa"), Ph.V("u")))); i += 2 }
                at("ii") -> { units += v("ii"); i += 2 }
                at("uu") -> { units += v("uu"); i += 2 }
                // A final "a" after a single consonant is usually ा ("jhola" झोला, "mera" मेरा).
                at("a") && tail == 1 && afterConsonant() -> {
                    val cluster = units.getOrNull(units.size - 2)?.isConsonant() == true
                    val aa = listOf<Ph>(Ph.V("aa"))
                    val inherent = listOf<Ph>(Ph.V("a"))
                    units += Unit(if (cluster && !finalAAfterClusterIsLong) listOf(inherent, aa) else listOf(aa, inherent))
                    i += 1
                }
                bengaliVowels && at("a") -> { units += Unit(listOf(listOf(Ph.V("aa")), listOf(Ph.V("a")))); i += 1 }
                at("a") -> { units += v("a"); i += 1 }
                at("i") -> { units += Unit(if (tail == 1) listOf(listOf(Ph.V("ii")), listOf(Ph.V("i"))) else listOf(listOf(Ph.V("i")), listOf(Ph.V("ii")))); i += 1 }
                at("u") -> { units += Unit(listOf(listOf(Ph.V("u")), listOf(Ph.V("uu")))); i += 1 }
                at("e") -> { units += v("e"); i += 1 }
                bengaliVowels && at("o") && afterConsonant() -> {
                    val o = listOf<Ph>(Ph.V("o"))
                    val inherent = listOf<Ph>(Ph.V("a"))
                    // "kemon" কেমন, "korbo" করবো: in a closed syllable "o" is the inherent vowel; "tomar" তোমার keeps ো.
                    units += Unit(if (tail > 1 && closedSyllable(s, i)) listOf(inherent, o) else listOf(o, inherent))
                    i += 1
                }
                at("o") -> { units += v("o"); i += 1 }
                // A final "n" after a vowel is often nasalization: "tapain" तपाईं, "main" मैं.
                !bengaliVowels && at("n") && tail == 1 && i > 0 && s[i - 1] in VOWEL_LETTERS && units.isNotEmpty() ->
                    { units += Unit(listOf(listOf(Ph.C("न")), listOf(Ph.Anusvara))); i += 1 }
                at("n") -> { units += alt("न", "ण"); i += 1 }
                at("t") -> { units += alt("त", "ट"); i += 1 }
                at("d") -> { units += alt("द", "ड"); i += 1 }
                else -> {
                    val letter = extraLetters[s[i]] ?: SINGLE[s[i]] ?: return emptyList()
                    units += c(letter)
                    i += 1
                }
            }
        }
        return units
    }

    /** True when the vowel at [i] is followed by a consonant cluster or a final consonant. */
    private fun closedSyllable(s: String, i: Int): Boolean {
        var k = i + 1
        while (k < s.length && s[k] !in VOWEL_LETTERS) k++
        val consonants = s.substring(i + 1, k)
        if (consonants.isEmpty()) return false
        if (k == s.length) return true
        return consonants.length >= 2 && consonants !in DIGRAPHS
    }

    /** Verb endings -cha/-chu/-chau/-chan/-chhin are written with छ ("garcha" → गर्छ). */
    private fun chhaEnding(s: String, i: Int): Boolean {
        val rest = s.substring(i + 2)
        return i >= 2 && rest in setOf("a", "u", "au", "an", "in", "e", "ha", "hu")
    }

    private fun c(letter: String) = Unit(listOf(listOf(Ph.C(letter))))
    private fun alt(first: String, second: String) = Unit(listOf(listOf(Ph.C(first)), listOf(Ph.C(second))))
    private fun v(key: String) = Unit(listOf(listOf(Ph.V(key))))

    private fun assemble(phonemes: List<Ph>, joinAll: Boolean): String {
        val out = StringBuilder()
        phonemes.forEachIndexed { index, ph ->
            when (ph) {
                is Ph.C -> {
                    out.append(ph.letter)
                    val next = phonemes.getOrNull(index + 1)
                    if (next is Ph.C && (joinAll || joins(ph.letter, next.letter, last = index + 1 == phonemes.lastIndex))) out.append(VIRAMA)
                }
                is Ph.V -> {
                    val (independent, matra) = VOWELS.getValue(ph.key)
                    out.append(if (phonemes.getOrNull(index - 1) is Ph.C) matra else independent)
                }
                Ph.Anusvara -> out.append("ं")
            }
        }
        return out.toString()
    }

    /** Usual conjuncts where Hindi and Bengali drop the inherent vowel in writing. */
    private fun joins(first: String, second: String, last: Boolean): Boolean =
        second in JOINING_SECOND || first == second || last || (first in NASALS && second in STOPS) || (first == "स" && second in setOf("त", "थ", "क", "प", "ट"))

    companion object {
        private const val VIRAMA = "्"
        private const val VOWEL_LETTERS = "aeiou"
        private val DIGRAPHS = setOf("kh", "gh", "ch", "jh", "th", "dh", "ph", "bh", "sh", "Th", "Dh", "Sh", "\u0001")
        private val JOINING_SECOND = setOf("य", "र", "व")
        private val NASALS = setOf("न", "म", "ण", "ङ", "ञ")
        private val STOPS = setOf("क", "ख", "ग", "घ", "च", "छ", "ज", "झ", "ट", "ठ", "ड", "ढ", "त", "थ", "द", "ध", "प", "फ", "ब", "भ")

        private val VOWELS = mapOf(
            "a" to ("अ" to ""), "aa" to ("आ" to "ा"), "i" to ("इ" to "ि"), "ii" to ("ई" to "ी"),
            "u" to ("उ" to "ु"), "uu" to ("ऊ" to "ू"), "e" to ("ए" to "े"), "ai" to ("ऐ" to "ै"),
            "o" to ("ओ" to "ो"), "au" to ("औ" to "ौ"),
        )

        private val SINGLE = mapOf(
            'k' to "क", 'g' to "ग", 'c' to "च", 'j' to "ज", 'p' to "प", 'b' to "ब", 'm' to "म",
            'y' to "य", 'r' to "र", 'l' to "ल", 'v' to "व", 's' to "स", 'h' to "ह",
        )
    }
}
