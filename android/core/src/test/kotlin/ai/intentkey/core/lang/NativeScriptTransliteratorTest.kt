package ai.intentkey.core.lang

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeScriptTransliteratorTest {

    private val hindi = HindiTransliterator()
    private val bengali = BengaliTransliterator()
    private val urdu = UrduTransliterator()
    private fun RomanTransliterator.top(word: String) = candidates(word).first()

    @Test
    fun `hindi common words and rules`() {
        assertEquals("क्या", hindi.top("kya"))
        assertEquals("है", hindi.top("hai"), "a final ai is ऐ in Hindi")
        assertEquals("नहीं", hindi.top("nahi"))
        assertEquals("मैं", hindi.top("main"))
        assertEquals("ज़रूर", hindi.top("zaroor"))
        // Rules: written Hindi keeps the inherent vowel between most consonants.
        assertEquals("करना", hindi.top("karna"))
        assertEquals("कितना", hindi.top("kitna"))
        assertEquals("मेरा", hindi.top("mera"))
        assertEquals("दोस्त", hindi.top("dost"), "a final cluster is joined")
        assertEquals("प्यार", hindi.top("pyar"))
        assertEquals("फ़ोन", hindi.top("fon"), "f keeps its nukta")
    }

    @Test
    fun `bengali common words and rules`() {
        assertEquals("কেমন", bengali.top("kemon"))
        assertEquals("আছো", bengali.top("acho"))
        assertEquals("ভালো", bengali.top("valo"), "v is ভ in romanized Bengali")
        assertEquals("আমি", bengali.top("ami"))
        // Rules: "o" in a closed syllable is the inherent vowel, "a" is া, y after a vowel is য়.
        assertEquals("করবো", bengali.top("korbo"))
        assertEquals("তোমার", bengali.top("tomar"))
        assertEquals("কোথায়", bengali.top("kothay"))
        assertEquals("বাংলা", bengali.top("bangla"))
        assertTrue(bengali.top("bondhu").contains('্'), "nasal + stop is a conjunct: বন্ধু")
    }

    @Test
    fun `bengali rules map devanagari to bengali letters`() {
        assertEquals("পাগল", bengali.top("pagol"), "a closed syllable keeps the inherent vowel")
        assertEquals("হয়", bengali.top("hoy"), "y after a vowel sound is য়")
        assertTrue("নদী" in bengali.candidates("nodi"), "an open-syllable o can be either; both are offered")
    }

    @Test
    fun `urdu common words and rules`() {
        assertEquals("کیا", urdu.top("kya"))
        assertEquals("ہے", urdu.top("hai"))
        assertEquals("نہیں", urdu.top("nahi"))
        assertEquals("السلام علیکم", urdu.top("assalam"))
        assertEquals("۔", urdu.fullStop)
        // Rules: short vowels aren't written, long ones are; a final e is ے; a final n after a long vowel is ں.
        assertEquals("کمرا", urdu.top("kamra"))
        assertTrue("لڑکے" in urdu.candidates("larke", limit = 6), "ر/ڑ alternatives are offered")
        assertEquals("ملے", urdu.top("mile"))
        assertEquals("جاتیں", urdu.top("jaatin"))
        assertTrue(urdu.candidates("sabar", limit = 6).any { it.startsWith("ص") }, "س/ص alternatives are offered")
    }

    @Test
    fun `loanwords stay as typed and picks are kept per language`() {
        val english = setOf("meeting")
        assertNull(hindi.suggest("meeting", { it in english }, emptySet()).autocorrect)
        assertNull(bengali.suggest("meeting", { it in english }, emptySet()).autocorrect)
        assertEquals("ہے", urdu.suggest("hai", { false }, emptySet()).autocorrect)

        val stored = mapOf("pasal" to "पसल", "hi:pyar" to "प्यार", "bn:valo" to "ভাল")
        assertEquals(mapOf("pasal" to "पसल"), RomanTransliterator.memoryFor("ne", stored))
        assertEquals("ভাল", RomanTransliterator.forLanguage("bn", stored)!!.candidates("valo").first())
        assertEquals("hi:pyar", RomanTransliterator.memoryKey("hi", "pyar"))
        assertNull(RomanTransliterator.forLanguage("en"))
    }
}
