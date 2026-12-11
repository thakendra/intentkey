package ai.intentkey.core

import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.VoiceTraits
import ai.intentkey.core.layout.KeyCode
import ai.intentkey.core.layout.KeyboardLayouts
import ai.intentkey.core.layout.LayoutOptions
import ai.intentkey.core.policy.AiBlockedReason
import ai.intentkey.core.policy.FieldPolicy
import ai.intentkey.core.policy.FieldPolicy.TYPE_CLASS_NUMBER
import ai.intentkey.core.policy.FieldPolicy.TYPE_CLASS_PHONE
import ai.intentkey.core.policy.FieldPolicy.TYPE_CLASS_TEXT
import ai.intentkey.core.policy.FieldPolicy.TYPE_NUMBER_VARIATION_PASSWORD
import ai.intentkey.core.policy.FieldPolicy.TYPE_TEXT_FLAG_MULTI_LINE
import ai.intentkey.core.policy.FieldPolicy.TYPE_TEXT_FLAG_NO_SUGGESTIONS
import ai.intentkey.core.policy.FieldPolicy.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
import ai.intentkey.core.policy.FieldPolicy.TYPE_TEXT_VARIATION_PASSWORD
import ai.intentkey.core.policy.FieldPolicy.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
import ai.intentkey.core.policy.FieldPolicy.TYPE_TEXT_VARIATION_WEB_PASSWORD
import ai.intentkey.core.policy.KeyboardMode
import ai.intentkey.core.voice.VoiceExamples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FieldPolicyTest {

    @Test
    fun `password fields allow typing only`() {
        for (variation in listOf(TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            val caps = FieldPolicy.evaluate(TYPE_CLASS_TEXT or variation, 0)
            assertTrue(caps.isSecure)
            assertFalse(caps.allowAiActions || caps.allowSuggestions || caps.allowLearning || caps.allowAutocorrect)
            assertEquals(AiBlockedReason.SECURE_FIELD, caps.aiBlockedReason)
        }
        val pin = FieldPolicy.evaluate(TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD, 0)
        assertTrue(pin.isSecure)
        assertEquals(KeyboardMode.NUMBER, pin.mode)
    }

    @Test
    fun `incognito fields block learning and AI`() {
        val caps = FieldPolicy.evaluate(TYPE_CLASS_TEXT, FieldPolicy.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(caps.allowLearning)
        assertFalse(caps.allowAiActions)
        assertEquals(AiBlockedReason.PRIVATE_FIELD, caps.aiBlockedReason)
        assertTrue(caps.allowSuggestions)
    }

    @Test
    fun `ordinary text allows everything`() {
        val caps = FieldPolicy.evaluate(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE, 0)
        assertTrue(caps.allowAiActions && caps.allowSuggestions && caps.allowLearning && caps.multiLine)
    }

    @Test
    fun `specialized fields keep typing but drop AI and autocorrect`() {
        val email = FieldPolicy.evaluate(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0)
        assertEquals(KeyboardMode.EMAIL, email.mode)
        assertFalse(email.allowAiActions || email.allowAutocorrect)
        val noSuggestions = FieldPolicy.evaluate(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0)
        assertFalse(noSuggestions.allowSuggestions || noSuggestions.allowAutocorrect)
        assertTrue(noSuggestions.allowAiActions)
        assertEquals(KeyboardMode.PHONE, FieldPolicy.evaluate(TYPE_CLASS_PHONE, 0).mode)
    }
}

class LayoutTest {

    @Test
    fun `every row fits the page width`() {
        for (language in listOf("en", "es", "fr", "de", "ar")) {
            for (options in listOf(
                LayoutOptions(language),
                LayoutOptions(language, numberRow = true, showLanguageKey = true),
                LayoutOptions(language, mode = KeyboardMode.EMAIL, showLanguageKey = true),
            )) {
                val pages = listOf(KeyboardLayouts.letters(options), KeyboardLayouts.symbols(options, false), KeyboardLayouts.symbols(options, true))
                for (page in pages) {
                    for (row in page.rows) {
                        val width = row.sumOf { it.width.toDouble() }
                        assertTrue(width <= page.units + 0.001, "$language ${page.kind} row too wide: $width > ${page.units}")
                    }
                    val bottom = page.rows.last()
                    assertEquals(page.units.toDouble(), bottom.sumOf { it.width.toDouble() }, 0.001)
                    assertTrue(bottom.any { it.code == KeyCode.Space } && bottom.any { it.code == KeyCode.Enter })
                    assertTrue(page.rows.flatten().any { it.code == KeyCode.Delete })
                }
            }
        }
    }

    @Test
    fun `language specific letters are on the main page`() {
        val spanish = KeyboardLayouts.letters(LayoutOptions("es")).rows.flatten().map { it.label }
        assertTrue("ñ" in spanish)
        val german = KeyboardLayouts.letters(LayoutOptions("de")).rows.flatten().map { it.label }
        assertTrue(listOf("ü", "ö", "ä", "z").all { it in german })
        assertFalse(KeyboardLayouts.letters(LayoutOptions("ar")).hasShift)
    }
}

class ActionAndVoiceTest {

    @Test
    fun `stored toolbar order survives unknown and missing ids`() {
        val parsed = IntentAction.parseOrder("translate,bogus,fix")
        assertEquals(IntentAction.TRANSLATE, parsed[0])
        assertEquals(IntentAction.FIX, parsed[1])
        assertEquals(IntentAction.defaultOrder.size, parsed.size)
        assertEquals(IntentAction.defaultOrder, IntentAction.parseOrder(null))
    }

    @Test
    fun `voice example changes with traits`() {
        val neutral = VoiceExamples.runningLate(VoiceTraits.Neutral)
        val formal = VoiceExamples.runningLate(VoiceTraits(formality = 4, warmth = 4))
        val terse = VoiceExamples.runningLate(VoiceTraits(brevity = 4, directness = 4))
        assertNotEquals(neutral, formal)
        assertTrue(formal.startsWith("Hello"))
        assertTrue(terse.length < neutral.length)
        assertTrue(neutral.first().isUpperCase())
    }
}
