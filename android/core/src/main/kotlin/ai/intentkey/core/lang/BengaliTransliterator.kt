package ai.intentkey.core.lang

/**
 * Romanized Bengali → Bengali script, on the device ("kemon acho" → "কেমন আছো").
 *
 * The phonetic rules build Devanagari, which maps letter for letter onto Bengali (the Unicode
 * blocks share a layout). Romanized Bengali uses "o" for the inherent vowel ("kemon" কেমন) and
 * "a" for া ("ami" আমি); "v" is ভ, as in "valo" ভালো.
 */
class BengaliTransliterator(memory: Map<String, String> = emptyMap()) : BrahmicTransliterator(memory) {
    override val language = "bn"
    override val lexicon get() = LEXICON
    override val viramaAlways = false
    override val finalAAfterClusterIsLong = true
    override val bengaliVowels = true

    override fun key(word: String) = normalizeKey(word)

    override fun fold(word: String) = word
        .replace("v", "bh")
        .replace("w", "bh")
        .replace("f", "ph")
        .replace("q", "k")
        .replace("z", "j")
        .replace("x", "ks")

    override fun toScript(devanagari: String): String {
        val out = StringBuilder(devanagari.length)
        devanagari.forEachIndexed { i, ch ->
            when {
                // Bengali has no separate va: व is written ব.
                ch == 'व' -> out.append('ব')
                // Medial and final y after a vowel (or a consonant's inherent vowel) is য় ("kothay" কোথায়).
                ch == 'य' && i > 0 && devanagari[i - 1] != '्' -> out.append("য়")
                ch == '।' -> out.append(ch)
                ch.code in 0x0900..0x097F -> out.append((ch.code + 0x80).toChar())
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    companion object {
        fun normalizeKey(word: String): String =
            word.lowercase().replace("ee", "ii").replace("oo", "uu")

        /** Everyday Bengali words with their standard spelling; the common romanizations of each. */
        val LEXICON: Map<String, List<String>> = RomanTransliterator.lex(
            ::normalizeKey,
            // Pronouns and question words
            "ami" to "আমি", "amar" to "আমার", "amake" to "আমাকে", "amay|amai" to "আমায়", "amra" to "আমরা", "amader" to "আমাদের",
            "tumi" to "তুমি", "tomar" to "তোমার", "tomake" to "তোমাকে", "tomay" to "তোমায়", "tomra" to "তোমরা", "tomader" to "তোমাদের",
            "apni" to "আপনি", "apnar" to "আপনার", "apnake" to "আপনাকে", "apnara" to "আপনারা", "tui" to "তুই", "tor" to "তোর",
            "toke" to "তোকে", "se|she" to "সে", "o" to "ও", "tar" to "তার", "take" to "তাকে", "tara" to "তারা", "tader" to "তাদের",
            "ora" to "ওরা", "ki" to "কি|কী", "keno" to "কেন", "kemon|kamon" to "কেমন", "kothay|kothai|kotha" to "কোথায়|কথা",
            "kobe" to "কবে", "ke" to "কে", "kono" to "কোনো", "kichu|kichhu|kicchu" to "কিছু", "sob|shob" to "সব", "eta" to "এটা",
            "ota" to "ওটা", "ei" to "এই", "oi" to "ওই", "ekhane|ekhaane" to "এখানে", "okhane" to "ওখানে", "kokhon|kakhon" to "কখন",
            "koto" to "কত", "kar" to "কার", "kake" to "কাকে", "jodi" to "যদি", "je" to "যে",
            // Being and common verbs
            "achi|achhi|achchi" to "আছি", "acho|achho|accho|acchho" to "আছো", "ache|achhe|ase" to "আছে", "achen|achhen" to "আছেন",
            "hobe" to "হবে", "hoy|hoi" to "হয়", "holo|hollo" to "হলো", "hoyeche|hoyechhe|hoise" to "হয়েছে", "chilo|chhilo|silo" to "ছিল",
            "chilam|chhilam" to "ছিলাম", "korbo" to "করবো", "korchi|korchhi" to "করছি", "korcho|korchho" to "করছো", "kori" to "করি",
            "koro" to "করো", "korun" to "করুন", "kore" to "করে", "korte" to "করতে", "korechi|korechhi" to "করেছি", "korlam" to "করলাম",
            "jabo" to "যাবো", "jacchi|jachhi|jachi" to "যাচ্ছি", "jao" to "যাও", "jete" to "যেতে", "gelo" to "গেল", "gechi|gechhi" to "গেছি",
            "asbo|ashbo" to "আসবো", "aschi|ashchi|asci" to "আসছি", "eso|esho" to "এসো", "elo" to "এলো", "khabo" to "খাবো", "khao" to "খাও",
            "kheyecho|kheyechho|khaiso" to "খেয়েছো", "khete" to "খেতে", "dekho" to "দেখো", "dekhbo" to "দেখবো", "dekhechi|dekhechhi" to "দেখেছি",
            "bolo" to "বলো", "bolbo" to "বলবো", "bolchi|bolchhi" to "বলছি", "bolechi|bolechhi" to "বলেছি", "bolun" to "বলুন",
            "jani" to "জানি", "jano" to "জানো", "jante" to "জানতে", "janina" to "জানি না", "bujhechi|bujhchi" to "বুঝেছি|বুঝছি",
            "bujhlam" to "বুঝলাম", "dao" to "দাও", "dibo|debo" to "দেবো", "nao" to "নাও", "nebo|nibo" to "নেবো", "pari" to "পারি",
            "parbo" to "পারবো", "parbe" to "পারবে", "chai" to "চাই", "lagbe" to "লাগবে", "lage" to "লাগে", "thako" to "থাকো",
            "thakbo" to "থাকবো", "pathabo" to "পাঠাবো", "pathiye" to "পাঠিয়ে", "kotha" to "কথা", "bhabchi|vabchi" to "ভাবছি",
            // Greetings and feelings
            "nomoskar|namaskar" to "নমস্কার", "dhonnobad|dhonnyobad|dhanyabad|dhonnobaad" to "ধন্যবাদ", "shubho|shuvo|subho" to "শুভ",
            "sokal|shokal" to "সকাল", "bhalo|valo" to "ভালো", "kharap" to "খারাপ", "thik" to "ঠিক", "accha|achha|acha" to "আচ্ছা",
            "haan|ha|hya" to "হ্যাঁ", "na" to "না", "nai|nei" to "নেই|নাই", "ji|jii" to "জি",
            "bhalobasha|bhalobasa|valobasha|valobasa" to "ভালোবাসা", "bhalobashi|bhalobasi|valobashi|valobasi" to "ভালোবাসি",
            "jonmodin|janmadin|jonmodine" to "জন্মদিন", "obhinondon|abhinandan|ovinondon" to "অভিনন্দন", "sundor|shundor" to "সুন্দর",
            "khushi|khusi" to "খুশি", "maf|maaf" to "মাফ", "durga" to "দুর্গা", "puja|pujo" to "পূজা|পুজো",
            // People and places
            "ma" to "মা", "baba" to "বাবা", "dada" to "দাদা", "didi" to "দিদি", "bhai|vai" to "ভাই", "bon" to "বোন",
            "bondhu|bandhu" to "বন্ধু", "chele|chhele" to "ছেলে", "meye" to "মেয়ে", "lok" to "লোক", "bari|baari" to "বাড়ি",
            "ghor" to "ঘর", "desh" to "দেশ", "bangla" to "বাংলা", "bangladesh" to "বাংলাদেশ", "kolkata" to "কলকাতা", "dhaka" to "ঢাকা",
            // Time
            "aaj|aj" to "আজ", "kal|kaal|kalke" to "কাল", "porshu|porsu" to "পরশু", "ekhon|akhon" to "এখন", "pore" to "পরে",
            "age" to "আগে", "taratari" to "তাড়াতাড়ি", "deri" to "দেরি", "din" to "দিন", "raat|rat" to "রাত", "bikel" to "বিকেল",
            "sondhya|shondha|sondha" to "সন্ধ্যা", "somoy|shomoy" to "সময়", "bochor|bochhor" to "বছর", "mash" to "মাস",
            // Small words
            "ar|aar" to "আর", "kintu" to "কিন্তু", "ba" to "বা", "tahole|tahle" to "তাহলে", "tai" to "তাই", "to" to "তো",
            "theke" to "থেকে", "diye" to "দিয়ে", "jonno|jonne" to "জন্য", "sathe|shathe" to "সাথে", "onek|anek" to "অনেক",
            "ektu" to "একটু", "khub" to "খুব", "beshi|besi" to "বেশি", "kom" to "কম", "shudhu|sudhu" to "শুধু", "abar" to "আবার",
            "shotti|sotti" to "সত্যি", "mane" to "মানে",
            // Things
            "taka" to "টাকা", "kaj|kaaj" to "কাজ", "khabar" to "খাবার", "jol" to "জল", "pani" to "পানি", "cha" to "চা", "boi" to "বই",
            "notun" to "নতুন", "purono|puran" to "পুরনো", "boro" to "বড়", "choto|chhoto" to "ছোট",
            // Numbers
            "ek" to "এক", "dui" to "দুই", "tin" to "তিন", "char" to "চার", "pach|panch" to "পাঁচ", "dosh" to "দশ", "eksho" to "একশো",
            "hajar" to "হাজার",
        )
    }
}
