package ai.intentkey.core.lang

/**
 * Romanized Nepali → Devanagari, on the device ("kasto cha" → "कस्तो छ").
 *
 * Every common romanization is accepted ("cha", "chha" and "xa" all give छ). Nepali writes a
 * virama between typed consonants ("garna" गर्न), and -cha verb endings use छ.
 */
class NepaliTransliterator(memory: Map<String, String> = emptyMap()) : BrahmicTransliterator(memory) {
    override val language = "ne"
    override val lexicon get() = LEXICON
    override val afterAWord get() = AFTER_A_WORD
    override val chhaEndings = true

    override fun key(word: String) = normalizeKey(word)

    override fun fold(word: String) = word
        .replace("w", "v")
        .replace("f", "ph")
        .replace("q", "k")
        .replace("z", "j")
        .replace("x", "chh")

    companion object {
        /** Readings that win when the word follows another word (postpositions). */
        private val AFTER_A_WORD = mapOf("ma" to "मा")

        /** Lexicon keys fold the same variants as the rules: lowercase, x→chh, w→v, ee→ii, oo→uu. */
        fun normalizeKey(word: String): String =
            word.lowercase().replace("x", "chh").replace("w", "v").replace("ee", "ii").replace("oo", "uu").replace("ou", "au")

        /**
         * Everyday words with their standard spelling. Several romanizations map to one word; a
         * romanization with two common readings ("ma" = म or मा) lists both, most common first.
         */
        val LEXICON: Map<String, List<String>> = RomanTransliterator.lex(
            ::normalizeKey,
            // Pronouns and question words
            "ma" to "म|मा", "malai" to "मलाई", "mero" to "मेरो", "hami" to "हामी", "hamro" to "हाम्रो", "hamilai" to "हामीलाई",
            "timi" to "तिमी", "timro" to "तिम्रो", "timilai" to "तिमीलाई", "tapai|tapain|tapaai" to "तपाईं",
            "tapaiko|tapainko" to "तपाईंको", "tapailai|tapainlai" to "तपाईंलाई", "u" to "ऊ", "uni" to "उनी", "unko" to "उनको",
            "uha|uhan|uhaa" to "उहाँ", "uhako|uhanko" to "उहाँको", "yo" to "यो", "tyo" to "त्यो", "yaha|yahan" to "यहाँ",
            "tyaha|tyahan" to "त्यहाँ", "kaha|kahan" to "कहाँ", "ko" to "को", "ke" to "के", "kina" to "किन", "kasari" to "कसरी",
            "kati" to "कति", "kun" to "कुन", "kahile" to "कहिले", "kasto" to "कस्तो", "yasto" to "यस्तो", "tyasto" to "त्यस्तो",
            "sabai" to "सबै", "kehi" to "केही", "kohi" to "कोही", "aru" to "अरू", "afno|aafno" to "आफ्नो", "hajur" to "हजुर",
            // Being and common verbs
            "cha|chha|xa" to "छ", "chu|chhu|xu" to "छु", "chau|chhau|xau" to "छौ", "chan|chhan|xan" to "छन्", "chhin|chin" to "छिन्",
            "ho" to "हो", "hoina" to "होइन", "haina" to "हैन", "thiyo" to "थियो", "thiye" to "थिए",
            "huncha|hunchha|hunxa" to "हुन्छ", "hudaina|hundaina" to "हुँदैन", "hola" to "होला", "bhayo" to "भयो",
            "bhaena|bhayena" to "भएन", "bhaeko|bhayeko" to "भएको", "huna" to "हुन", "hunu" to "हुनु", "hune" to "हुने",
            "hunuhuncha|hunuhunchha" to "हुनुहुन्छ", "garnu" to "गर्नु", "gara" to "गर", "garchu|garchhu" to "गर्छु",
            "garcha|garchha" to "गर्छ", "gareko" to "गरेको", "garera" to "गरेर", "garnus|garnuhos|garnuhosh" to "गर्नुहोस्",
            "garna" to "गर्न", "garne" to "गर्ने", "garnuhuncha|garnuhunchha" to "गर्नुहुन्छ", "garnuparcha|garnuparchha" to "गर्नुपर्छ",
            "janu|jaanu" to "जानु", "jane|jaane" to "जाने", "jandai|jaadai" to "जाँदै", "gayo" to "गयो", "januhuncha|jaanuhuncha" to "जानुहुन्छ",
            "aaunu|aunu" to "आउनु", "aauchu|auchu|aaunchu" to "आउँछु", "aaucha|aucha|aauncha" to "आउँछ", "aayo|ayo" to "आयो",
            "aaunus|aaunuhos" to "आउनुहोस्", "aaunuhuncha|aunuhuncha" to "आउनुहुन्छ", "aauna|auna" to "आउन",
            "khanu" to "खानु", "khana" to "खाना", "khayo" to "खायो", "khanus|khanuhos" to "खानुहोस्", "basnu" to "बस्नु",
            "bolnu" to "बोल्नु", "bhannu" to "भन्नु", "bhanyo" to "भन्यो", "bhane" to "भने", "bhanera" to "भनेर",
            "bhannuhos|bhannus" to "भन्नुहोस्", "dinu" to "दिनु", "diyo" to "दियो", "dinus|dinuhos" to "दिनुहोस्",
            "linu" to "लिनु", "liyo" to "लियो", "sakdina" to "सक्दिन", "sakchu|sakchhu" to "सक्छु", "sakincha|sakinchha" to "सकिन्छ",
            "sakdaina" to "सक्दैन", "parcha|parchha" to "पर्छ", "chahiyo" to "चाहियो", "chaincha|chahincha|chahinchha" to "चाहिन्छ",
            "thaha|thaaha" to "थाहा", "milcha|milchha" to "मिल्छ", "mildaina" to "मिल्दैन", "herna" to "हेर्न", "hernus|hernuhos" to "हेर्नुहोस्",
            "sunnu" to "सुन्नु", "padhnu" to "पढ्नु", "lekhnu" to "लेख्नु", "bujhe|bujhen" to "बुझेँ", "bujhnu" to "बुझ्नु",
            "bujhina|bujhena" to "बुझिनँ", "sochnu" to "सोच्नु", "lagcha|lagchha" to "लाग्छ", "lagyo" to "लाग्यो",
            "pathaunu" to "पठाउनु", "pathaidinu" to "पठाइदिनु", "pathaye|pathaen" to "पठाएँ", "parkhanus|parkhanuhos" to "पर्खनुहोस्",
            // Greetings and feelings
            "namaste" to "नमस्ते", "namaskar" to "नमस्कार", "dhanyabad|dhanyavad|dhanyawad" to "धन्यवाद", "maf|maaf" to "माफ",
            "ramro" to "राम्रो", "naramro" to "नराम्रो", "thik|theek" to "ठीक", "sanchai" to "सन्चै", "khusi|khushi" to "खुसी",
            "maya" to "माया", "badhai" to "बधाई", "shubhakamana|subhakamana" to "शुभकामना", "shubha|subha" to "शुभ",
            "janmadin" to "जन्मदिन", "prem" to "प्रेम", "bihe" to "बिहे", "dashain|dasain" to "दशैं", "tihar" to "तिहार",
            // People and places
            "aama" to "आमा", "buba" to "बुबा", "baba" to "बाबा", "dai|daai" to "दाइ", "didi" to "दिदी", "bhai" to "भाइ",
            "bahini" to "बहिनी", "sathi" to "साथी", "parivar|pariwar" to "परिवार", "ghar" to "घर", "gaun" to "गाउँ",
            "shahar|sahar" to "शहर", "desh" to "देश", "nepal" to "नेपाल", "nepali" to "नेपाली", "kathmandu" to "काठमाडौं",
            "pokhara" to "पोखरा",
            // Time
            "aaja|aja" to "आज", "bholi" to "भोलि", "hijo" to "हिजो", "parsi" to "पर्सि", "ahile|aile" to "अहिले",
            "pachi|pachhi" to "पछि", "pahila|pahile" to "पहिला", "agadi" to "अगाडि", "chito|chhito" to "छिटो", "dhilo" to "ढिलो",
            "din" to "दिन", "raat|rat" to "रात", "bihana" to "बिहान", "beluka" to "बेलुका", "hapta" to "हप्ता", "mahina" to "महिना",
            "barsa|barsha" to "वर्ष", "samay" to "समय",
            // Small words
            "ali" to "अलि", "dherai" to "धेरै", "thorai" to "थोरै", "pani" to "पनि|पानी", "paani" to "पानी", "ra" to "र",
            "ani" to "अनि", "tara" to "तर", "ki" to "कि", "yadi" to "यदि", "lai" to "लाई", "le" to "ले", "bata" to "बाट",
            "sanga" to "सँग", "samma" to "सम्म", "lagi" to "लागि", "hai" to "है", "ni" to "नि", "ta" to "त", "re|rey" to "रे",
            "la" to "ल", "hoki" to "हो कि",
            // Things
            "paisa" to "पैसा", "rupaiya|rupaiyan" to "रुपैयाँ", "kura" to "कुरा", "kam|kaam" to "काम", "kitab" to "किताब",
            "chiya" to "चिया", "bhat" to "भात", "dal" to "दाल", "tarkari" to "तरकारी", "mitho" to "मीठो", "sundar" to "सुन्दर",
            "naya|nayaa" to "नयाँ", "purano" to "पुरानो", "thulo" to "ठूलो", "sano" to "सानो",
            // Numbers
            "ek" to "एक", "dui" to "दुई", "tin" to "तीन", "char|chaar" to "चार", "panch|paanch" to "पाँच", "das" to "दस",
            "saya|say" to "सय", "hajar" to "हजार",
        )
    }
}
