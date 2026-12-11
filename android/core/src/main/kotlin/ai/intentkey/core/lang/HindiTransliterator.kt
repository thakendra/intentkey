package ai.intentkey.core.lang

/**
 * Romanized Hindi (Hinglish) → Devanagari, on the device ("kya haal hai" → "क्या हाल है").
 *
 * Unlike Nepali, written Hindi keeps the inherent vowel between most typed consonants
 * ("karna" करना) and a final "ai" is ऐ ("hai" है). Urdu-origin f and z keep their nukta (फ़, ज़).
 */
class HindiTransliterator(memory: Map<String, String> = emptyMap()) : BrahmicTransliterator(memory) {
    override val language = "hi"
    override val lexicon get() = LEXICON
    override val viramaAlways = false
    override val finalAiIsDiphthong = true
    override val finalAAfterClusterIsLong = true
    override val extraLetters = mapOf('f' to "फ़", 'z' to "ज़")

    override fun key(word: String) = normalizeKey(word)

    override fun fold(word: String) = word
        .replace("w", "v")
        .replace("q", "k")
        .replace("x", "ks")

    companion object {
        fun normalizeKey(word: String): String =
            word.lowercase().replace("w", "v").replace("ee", "ii").replace("oo", "uu").replace("ou", "au")

        /** Everyday Hindi words with their standard spelling; the common romanizations of each. */
        val LEXICON: Map<String, List<String>> = RomanTransliterator.lex(
            ::normalizeKey,
            // Pronouns and question words
            "main|mai" to "मैं", "mein" to "में", "mujhe|mujhko" to "मुझे", "mera" to "मेरा", "meri" to "मेरी", "mere" to "मेरे",
            "hum|ham" to "हम", "humein|hamein|hume|hame" to "हमें", "hamara|humara" to "हमारा", "hamari|humari" to "हमारी",
            "hamare|humare" to "हमारे", "tum" to "तुम", "tumhe|tumhein" to "तुम्हें", "tumhara" to "तुम्हारा", "tumhari" to "तुम्हारी",
            "aap|ap" to "आप", "aapka|apka" to "आपका", "aapki|apki" to "आपकी", "aapke|apke" to "आपके", "aapko|apko" to "आपको",
            "woh|wo|vo|voh" to "वो|वह", "yeh|ye" to "ये|यह", "wahan|vahan|vaha" to "वहाँ", "yahan|yaha" to "यहाँ",
            "kahan|kaha" to "कहाँ", "kya" to "क्या", "kyun|kyon|kyu|kyo" to "क्यों", "kaise|kese" to "कैसे", "kaisa|kesa" to "कैसा",
            "kaisi|kesi" to "कैसी", "kab" to "कब", "kaun|kon" to "कौन", "kitna" to "कितना", "kitne" to "कितने", "kitni" to "कितनी",
            "koi" to "कोई", "kuch|kuchh" to "कुछ", "sab" to "सब", "sabhi" to "सभी", "apna" to "अपना", "apni" to "अपनी", "apne" to "अपने",
            "use" to "उसे", "usse|usase" to "उससे", "uska" to "उसका", "uski" to "उसकी", "uske" to "उसके", "unka" to "उनका",
            "unki" to "उनकी", "unke" to "उनके", "unhe|unhein" to "उन्हें", "inhe|inhein" to "इन्हें", "jo" to "जो", "jab" to "जब",
            // Being and common verbs
            "hai|he" to "है", "hain" to "हैं", "hoon|hun|hu" to "हूँ", "ho" to "हो", "tha" to "था", "thi" to "थी", "the" to "थे",
            "hoga" to "होगा", "hogi" to "होगी", "honge" to "होंगे", "hona" to "होना", "hua" to "हुआ", "hui" to "हुई", "hue|huye" to "हुए",
            "raha" to "रहा", "rahi" to "रही", "rahe" to "रहे", "karna" to "करना", "karo" to "करो", "karta" to "करता", "karti" to "करती",
            "karte" to "करते", "kar" to "कर", "kiya" to "किया", "kijiye|kijie" to "कीजिए", "karenge" to "करेंगे", "karunga" to "करूँगा",
            "karungi" to "करूँगी", "karein|karen" to "करें", "jana" to "जाना", "jao" to "जाओ", "jata" to "जाता", "jati|jaati" to "जाती",
            "jate|jaate" to "जाते", "gaya" to "गया", "gayi|gai" to "गई", "gaye" to "गए", "jaunga" to "जाऊँगा", "jaungi" to "जाऊँगी",
            "aana|ana" to "आना", "aao|ao" to "आओ", "aaya|aya" to "आया", "aayi|ayi|aai" to "आई", "aaye|aye" to "आए",
            "aaunga|aunga" to "आऊँगा", "aaungi|aungi" to "आऊँगी", "aaiye|aiye" to "आइए", "dena" to "देना", "do" to "दो", "diya" to "दिया",
            "de" to "दे", "dijiye|dijie" to "दीजिए", "lena" to "लेना", "lo" to "लो", "liya" to "लिया", "le" to "ले", "khana" to "खाना",
            "khaya" to "खाया", "piina|pina" to "पीना", "dekhna" to "देखना", "dekho" to "देखो", "dekha" to "देखा", "suno" to "सुनो",
            "suna" to "सुना", "bolo" to "बोलो", "bola" to "बोला", "batao" to "बताओ", "bata" to "बता", "batana" to "बताना",
            "samajh" to "समझ", "samjha" to "समझा", "samjhe" to "समझे", "sakta" to "सकता", "sakti" to "सकती", "sakte" to "सकते",
            "chahiye|chahie" to "चाहिए", "chahta" to "चाहता", "chahti" to "चाहती", "milna" to "मिलना", "mila" to "मिला", "milte" to "मिलते",
            "lagta" to "लगता", "lagti" to "लगती", "laga" to "लगा", "pata" to "पता", "bhejna" to "भेजना", "bhej" to "भेज", "bheja" to "भेजा",
            "bhejo" to "भेजो", "rakh" to "रख", "rakho" to "रखो", "ruko" to "रुको", "rukiye|rukie" to "रुकिए", "chalo" to "चलो", "chal" to "चल",
            "baat" to "बात", "baith" to "बैठ", "baitho" to "बैठो", "soch" to "सोच", "socho" to "सोचो", "padh|parh" to "पढ़",
            "padho|parho" to "पढ़ो", "likh" to "लिख", "likho" to "लिखो", "pucho|puucho|pucha" to "पूछो", "bataiye|bataie" to "बताइए",
            // Greetings and feelings
            "namaste" to "नमस्ते", "namaskar" to "नमस्कार", "dhanyavad|dhanyavaad|dhanyabad" to "धन्यवाद", "shukriya" to "शुक्रिया",
            "maaf|maf" to "माफ़", "maafi|mafi" to "माफ़ी", "accha|achha|acha" to "अच्छा", "acchi|achhi|achi" to "अच्छी",
            "acche|achhe|ache" to "अच्छे", "thik|theek" to "ठीक", "badhai" to "बधाई", "shubh" to "शुभ", "janmdin|janamdin" to "जन्मदिन",
            "mubarak" to "मुबारक", "pyar|pyaar" to "प्यार", "khush" to "ख़ुश", "khushi" to "ख़ुशी", "diwali|divali" to "दिवाली",
            "holi" to "होली", "bahut|bohot|bahot" to "बहुत", "zarur|zaruur|jarur" to "ज़रूर", "haan|han" to "हाँ", "nahi|nahin|nai" to "नहीं",
            "na" to "ना", "ji" to "जी", "bas" to "बस", "bilkul" to "बिल्कुल", "sundar" to "सुंदर", "mushkil" to "मुश्किल",
            "aasan|asan" to "आसान", "sahi" to "सही", "galat|ghalat" to "ग़लत", "dhyan" to "ध्यान",
            // People and places
            "maa|ma" to "माँ", "papa" to "पापा", "bhai" to "भाई", "bhaiya|bhaiyya" to "भैया", "didi" to "दीदी", "behen|bahan|behan" to "बहन",
            "dost" to "दोस्त", "beta" to "बेटा", "beti" to "बेटी", "log" to "लोग", "ghar" to "घर", "bhagvan|bhagwan" to "भगवान",
            "bharat" to "भारत", "hindi" to "हिंदी", "dilli|delhi" to "दिल्ली", "mumbai" to "मुंबई",
            // Time
            "aaj|aj" to "आज", "kal" to "कल", "parso|parson" to "परसों", "abhi" to "अभी", "ab" to "अब", "baad|bad" to "बाद",
            "pehle|pahle" to "पहले", "jaldi" to "जल्दी", "der" to "देर", "din" to "दिन", "raat|rat" to "रात", "subah|subha" to "सुबह",
            "shaam|sham" to "शाम", "hafta" to "हफ़्ता", "mahina" to "महीना", "saal|sal" to "साल", "samay" to "समय", "vakt|vaqt" to "वक़्त",
            // Small words
            "aur|or" to "और", "ya" to "या", "lekin" to "लेकिन", "par" to "पर", "magar" to "मगर", "toh|to" to "तो", "bhi" to "भी",
            "hi" to "ही", "se" to "से", "ko" to "को", "ka" to "का", "ki" to "की", "ke" to "के", "me" to "में", "tak" to "तक",
            "liye|lie" to "लिए", "saath|sath" to "साथ", "agar" to "अगर", "kyunki|kyuki|kyonki" to "क्योंकि", "phir|fir" to "फिर",
            "sirf" to "सिर्फ़", "thoda" to "थोड़ा", "thodi" to "थोड़ी", "zyada|jyada|jada" to "ज़्यादा", "kam" to "कम|काम",
            "sach" to "सच", "vala|wala" to "वाला", "vali|wali" to "वाली", "vale|wale" to "वाले", "aisa|esa" to "ऐसा", "vaisa|waisa" to "वैसा",
            // Things
            "paisa" to "पैसा", "paise" to "पैसे", "rupaye|rupay|rupees" to "रुपये", "kaam" to "काम", "paani|pani" to "पानी", "chai" to "चाय",
            "kitab|kitaab" to "किताब", "naya" to "नया", "nayi|nai" to "नई", "purana" to "पुराना", "bada|bara" to "बड़ा", "badi|bari" to "बड़ी",
            "chota|chhota" to "छोटा", "choti|chhoti" to "छोटी", "khana" to "खाना", "kapde|kapre" to "कपड़े", "gaadi|gadi" to "गाड़ी",
            // Numbers
            "ek" to "एक", "teen|tiin" to "तीन", "char|chaar" to "चार", "paanch|panch" to "पाँच", "das" to "दस", "sau" to "सौ",
            "hazaar|hazar|hajar" to "हज़ार",
        )
    }
}
