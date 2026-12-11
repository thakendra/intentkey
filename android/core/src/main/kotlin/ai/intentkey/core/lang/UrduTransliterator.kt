package ai.intentkey.core.lang

/**
 * Roman Urdu → Urdu script, on the device ("kya haal hai" → "کیا حال ہے").
 *
 * Urdu doesn't write short vowels and has several letters for one sound (s: س ص ث; z: ز ذ ض ظ;
 * h: ہ ح), so the lexicon carries the standard spelling of common words and the rules give the
 * likely spelling of the rest, with alternatives for the ambiguous letters.
 */
class UrduTransliterator(memory: Map<String, String> = emptyMap()) : RomanTransliterator(memory) {
    override val language = "ur"
    override val fullStop = "۔"
    override val lexicon get() = LEXICON

    override fun key(word: String) = normalizeKey(word)

    /** One stretch of input and its ranked spellings. */
    private class Unit(val options: List<String>, val vowel: Boolean)

    override fun ruleCandidates(word: String, limit: Int): List<String> {
        val units = tokenize(normalizeKey(word))
        if (units.isEmpty()) return emptyList()
        var beam = listOf("" to 0)
        for (unit in units) {
            beam = beam.flatMap { (text, cost) -> unit.options.mapIndexed { i, option -> (text + option) to (cost + i) } }
                .sortedBy { it.second }
                .take(limit * 3)
        }
        return beam.map { it.first }.filter { it.isNotEmpty() }.distinct().take(limit)
    }

    private fun tokenize(s: String): List<Unit> {
        val units = ArrayList<Unit>()
        var i = 0
        fun at(prefix: String) = s.startsWith(prefix, i)
        while (i < s.length) {
            val initial = units.isEmpty()
            val vowel = VOWELS.firstOrNull { at(it) }
            if (vowel != null) {
                val final = i + vowel.length == s.length
                // "main" میں, "nahin" نہیں, "haan" ہاں: n after a long vowel at the end is nasal.
                val nasalEnd = !final && i + vowel.length == s.length - 1 && s.last() == 'n' && vowel != "a"
                val options = when {
                    initial -> INITIAL.getValue(vowel)
                    // Before the nasal ں the vowel keeps its letter: "hain" ہیں, "nahin" نہیں.
                    nasalEnd -> NASAL.getValue(vowel)
                    final -> FINAL.getValue(vowel)
                    else -> MEDIAL.getValue(vowel)
                }
                units += Unit(options, vowel = true)
                i += vowel.length
                if (nasalEnd) {
                    units += Unit(listOf("ں", "ن"), vowel = false)
                    i += 1
                }
                continue
            }
            val consonant = CONSONANTS.firstOrNull { at(it.first) } ?: return emptyList()
            // A final h after a vowel is the silent ہ ("yeh" یہ, "woh" وہ).
            val options = if (consonant.first == "h" && i == s.length - 1 && units.lastOrNull()?.vowel == true) listOf("ہ", "ح") else consonant.second
            units += Unit(options, vowel = false)
            i += consonant.first.length
        }
        return units
    }

    companion object {
        fun normalizeKey(word: String): String =
            word.lowercase().replace("ee", "ii").replace("oo", "uu").replace("w", "v")

        private val VOWELS = listOf("aa", "ii", "uu", "ai", "au", "ei", "a", "i", "u", "e", "o")

        private val INITIAL = mapOf(
            "a" to listOf("ا"), "aa" to listOf("آ"), "i" to listOf("ا", "ای"), "ii" to listOf("ای"), "u" to listOf("ا", "او"),
            "uu" to listOf("او"), "e" to listOf("ای"), "ai" to listOf("ای", "اے"), "au" to listOf("او"), "ei" to listOf("ای"), "o" to listOf("او"),
        )
        private val MEDIAL = mapOf(
            "a" to listOf("", "ا"), "aa" to listOf("ا"), "i" to listOf("", "ی"), "ii" to listOf("ی"), "u" to listOf("", "و"),
            "uu" to listOf("و"), "e" to listOf("ی"), "ai" to listOf("ی", "ے"), "au" to listOf("و"), "ei" to listOf("ی"), "o" to listOf("و"),
        )
        private val FINAL = mapOf(
            "a" to listOf("ا", "ہ"), "aa" to listOf("ا"), "i" to listOf("ی"), "ii" to listOf("ی"), "u" to listOf("و"),
            "uu" to listOf("و"), "e" to listOf("ے", "ی"), "ai" to listOf("ے", "ئی"), "au" to listOf("ؤ", "و"), "ei" to listOf("ئی", "ے"),
            "o" to listOf("و"),
        )

        private val NASAL = mapOf(
            "aa" to listOf("ا"), "i" to listOf("ی"), "ii" to listOf("ی"), "u" to listOf("و"), "uu" to listOf("و"), "e" to listOf("ی"),
            "ai" to listOf("ی", "ئی"), "au" to listOf("و"), "ei" to listOf("ئی", "ی"), "o" to listOf("و"),
        )

        /** Longest first; the first spelling of each is the most common. */
        private val CONSONANTS: List<Pair<String, List<String>>> = listOf(
            "chh" to listOf("چھ"), "bh" to listOf("بھ"), "ph" to listOf("پھ"), "th" to listOf("تھ", "ٹھ"), "jh" to listOf("جھ"),
            "dh" to listOf("دھ", "ڈھ"), "ch" to listOf("چ"), "kh" to listOf("خ", "کھ"), "gh" to listOf("غ", "گھ"), "sh" to listOf("ش"),
            "zh" to listOf("ژ"), "b" to listOf("ب"), "p" to listOf("پ"), "t" to listOf("ت", "ٹ", "ط"), "j" to listOf("ج"),
            "d" to listOf("د", "ڈ"), "r" to listOf("ر", "ڑ"), "z" to listOf("ز", "ذ", "ض"), "s" to listOf("س", "ص", "ث"),
            "f" to listOf("ف"), "q" to listOf("ق"), "k" to listOf("ک"), "g" to listOf("گ"), "l" to listOf("ل"), "m" to listOf("م"),
            "n" to listOf("ن"), "v" to listOf("و"), "h" to listOf("ہ", "ح"), "y" to listOf("ی"), "x" to listOf("کس"), "c" to listOf("ک"),
        )

        /** Everyday Urdu words with their standard spelling; the common romanizations of each. */
        val LEXICON: Map<String, List<String>> = RomanTransliterator.lex(
            ::normalizeKey,
            // Pronouns and question words
            "main|mai" to "میں", "mujhe|mujhay" to "مجھے", "mera" to "میرا", "meri" to "میری", "mere|meray" to "میرے",
            "hum|ham" to "ہم", "humein|hamein|hume" to "ہمیں", "hamara|humara" to "ہمارا", "hamari|humari" to "ہماری", "tum" to "تم",
            "tumhe|tumhein" to "تمہیں", "tumhara" to "تمہارا", "tumhari" to "تمہاری", "aap|ap" to "آپ", "woh|wo|vo" to "وہ",
            "yeh|ye|yah" to "یہ", "wahan|vahan" to "وہاں", "yahan|yahaan" to "یہاں", "kahan|kahaan" to "کہاں", "kya|kia" to "کیا",
            "kyun|kyon|kyu" to "کیوں", "kaise|kese|kaisay" to "کیسے", "kaisa|kesa" to "کیسا", "kaisi|kesi" to "کیسی", "kab" to "کب",
            "kaun|kon" to "کون", "kitna" to "کتنا", "kitne" to "کتنے", "koi" to "کوئی", "kuch|kuchh" to "کچھ", "sab" to "سب",
            "apna" to "اپنا", "apni" to "اپنی", "apne" to "اپنے", "uska" to "اس کا", "unka" to "ان کا", "jo" to "جو", "jab" to "جب",
            // Being and common verbs
            "hai|he|hay" to "ہے", "hain|hen" to "ہیں", "hoon|hun|hu" to "ہوں", "ho" to "ہو", "tha" to "تھا", "thi" to "تھی", "the" to "تھے",
            "hoga" to "ہوگا", "hogi" to "ہوگی", "hona" to "ہونا", "hua|huwa" to "ہوا", "raha" to "رہا", "rahi" to "رہی", "rahe" to "رہے",
            "karna" to "کرنا", "karo" to "کرو", "karta" to "کرتا", "karti" to "کرتی", "karte" to "کرتے", "kar" to "کر", "kiya" to "کیا",
            "kijiye|kijiey" to "کیجیے", "karein|karen" to "کریں", "jana" to "جانا", "jao" to "جاؤ", "gaya" to "گیا", "gayi|gai" to "گئی",
            "gaye" to "گئے", "aana|ana" to "آنا", "aao|ao" to "آؤ", "aaya|aya" to "آیا", "aayi|ayi" to "آئی", "aaye|aye" to "آئے",
            "dena" to "دینا", "do" to "دو", "diya" to "دیا", "lena" to "لینا", "lo" to "لو", "liya" to "لیا", "khana" to "کھانا",
            "dekho" to "دیکھو", "dekha" to "دیکھا", "suno" to "سنو", "bolo" to "بولو", "batao" to "بتاؤ", "samajh" to "سمجھ",
            "sakta" to "سکتا", "sakti" to "سکتی", "sakte" to "سکتے", "chahiye|chahie" to "چاہیے", "mila" to "ملا", "lagta" to "لگتا",
            "pata" to "پتا", "bhejo" to "بھیجو", "chalo" to "چلو", "baat" to "بات", "milte" to "ملتے", "bataen|batayen" to "بتائیں",
            // Greetings and feelings
            "assalam|asalam|assalamualaikum|asalamualaikum|aoa" to "السلام علیکم", "walaikum|walaikumsalam|walaikumassalam" to "وعلیکم السلام",
            "salam" to "سلام", "shukriya|shukria" to "شکریہ", "meherbani|mehrbani" to "مہربانی", "maaf|maf" to "معاف",
            "acha|achha|accha" to "اچھا", "achi|achhi|acchi" to "اچھی", "ache|achhe|acche" to "اچھے", "theek|thik" to "ٹھیک",
            "mubarak" to "مبارک", "eid" to "عید", "khuda" to "خدا", "allah" to "اللہ", "inshallah|inshaallah" to "ان شاء اللہ",
            "mashallah|mashaallah" to "ماشاءاللہ", "alhamdulillah" to "الحمدللہ", "khush" to "خوش", "khushi" to "خوشی", "pyar|pyaar" to "پیار",
            "bohat|bahut|bohot" to "بہت", "zaroor|zarur" to "ضرور", "haan|han" to "ہاں", "nahi|nahin|nai" to "نہیں", "ji" to "جی",
            "bas" to "بس", "bilkul" to "بالکل", "dua" to "دعا", "janab" to "جناب", "haal|hal" to "حال",
            // People and places
            "ammi" to "امی", "abbu|abu" to "ابو", "bhai" to "بھائی", "behen|bahen|behan" to "بہن", "dost" to "دوست", "beta" to "بیٹا",
            "beti" to "بیٹی", "log" to "لوگ", "ghar" to "گھر", "pakistan" to "پاکستان", "urdu" to "اردو", "lahore" to "لاہور", "karachi" to "کراچی",
            // Time
            "aaj|aj" to "آج", "kal" to "کل", "abhi" to "ابھی", "ab" to "اب", "baad|bad" to "بعد", "pehle|pahle" to "پہلے", "jaldi" to "جلدی",
            "der" to "دیر", "din" to "دن", "raat|rat" to "رات", "subah" to "صبح", "shaam|sham" to "شام", "hafta" to "ہفتہ", "mahina" to "مہینہ",
            "saal|sal" to "سال", "waqt|vaqt" to "وقت",
            // Small words
            "aur|or" to "اور", "ya" to "یا", "lekin" to "لیکن", "par" to "پر", "magar" to "مگر", "toh|to" to "تو", "bhi" to "بھی",
            "hi" to "ہی", "se" to "سے", "ko" to "کو", "ka" to "کا", "ki" to "کی", "ke" to "کے", "mein|me" to "میں", "tak" to "تک",
            "liye|lie" to "لیے", "saath|sath" to "ساتھ", "agar" to "اگر", "kyunke|kyunki|kyuki|kyonke" to "کیونکہ", "phir|fir" to "پھر",
            "sirf" to "صرف", "thoda|thora" to "تھوڑا", "zyada|ziada|zayada" to "زیادہ", "kam" to "کم|کام", "sach" to "سچ",
            "wala" to "والا", "wali" to "والی", "wale" to "والے",
            // Things
            "paisa" to "پیسہ", "paise|pese" to "پیسے", "rupay|rupaye|rupees" to "روپے", "kaam" to "کام", "paani|pani" to "پانی",
            "chai|chaye" to "چائے", "kitab|kitaab" to "کتاب", "naya" to "نیا", "nayi|nai" to "نئی", "purana" to "پرانا", "bara|bada" to "بڑا",
            "chota|chhota" to "چھوٹا", "khubsurat|khoobsurat" to "خوبصورت", "mushkil" to "مشکل", "asaan|aasan" to "آسان", "sahi" to "صحیح",
            "ghalat|galat" to "غلط", "khabar" to "خبر", "sawal|savaal" to "سوال", "jawab|javab" to "جواب", "zindagi" to "زندگی", "shukar|shukr" to "شکر",
            // Numbers
            "ek" to "ایک", "teen|tiin" to "تین", "char|chaar" to "چار", "paanch|panch" to "پانچ", "das" to "دس", "sau" to "سو",
            "hazaar|hazar" to "ہزار",
        )
    }
}
