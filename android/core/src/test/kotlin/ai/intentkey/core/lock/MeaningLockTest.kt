package ai.intentkey.core.lock

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProtectedSpanExtractorTest {

    private val english = ProtectedSpanExtractor { word, language ->
        if (language == "en") word in setOf("hey", "can", "please", "send", "the", "tell", "thanks") else null
    }

    private fun kinds(text: String, language: String = "en", settings: LockSettings = LockSettings()) =
        english.extract(text, language, settings).map { it.text to it.kind }

    @Test
    fun `finds amounts, times, dates, names and links`() {
        val spans = kinds("Hey, can you pay Maria Lopez \$1,250.50 by Friday at 3pm? Details: https://ex.com/a?b=1")
        assertTrue("Maria Lopez" to LockKind.NAME in spans)
        assertTrue("\$1,250.50" to LockKind.AMOUNT in spans)
        assertTrue("Friday" to LockKind.DATE_TIME in spans)
        assertTrue("3pm" to LockKind.DATE_TIME in spans)
        assertTrue("https://ex.com/a?b=1" to LockKind.LINK in spans)
        assertTrue(spans.none { it.first == "Hey" })
    }

    @Test
    fun `finds emails, mentions and percentages`() {
        val spans = kinds("Ping @sam_k or write to ana.b@mail.co about the 15% discount on 12/05.")
        assertTrue("@sam_k" to LockKind.MENTION in spans)
        assertTrue("ana.b@mail.co" to LockKind.EMAIL in spans)
        assertTrue("15%" to LockKind.AMOUNT in spans)
        assertTrue("12/05" to LockKind.DATE_TIME in spans)
    }

    @Test
    fun `finds negation including contractions`() {
        val spans = kinds("I don't think we should, and never on weekends.")
        assertTrue("don't" to LockKind.NEGATION in spans)
        assertTrue("never" to LockKind.NEGATION in spans)
    }

    @Test
    fun `english month names need capitals and verbs are ignored`() {
        val spans = kinds("You may march on. See you in March or on May 5.")
        assertTrue(spans.none { it.first == "may" || it.first == "march" })
        assertTrue("March" to LockKind.DATE_TIME in spans)
        assertTrue("May" to LockKind.DATE_TIME in spans)
    }

    @Test
    fun `locked phrases and disabled categories`() {
        val settings = LockSettings(names = false, numbers = false, phrases = listOf("Project Atlas"))
        val spans = kinds("Project Atlas ships in 3 weeks with Maria.", settings = settings)
        assertTrue("Project Atlas" to LockKind.PHRASE in spans)
        assertTrue(spans.none { it.second == LockKind.NAME || it.second == LockKind.NUMBER })
    }

    @Test
    fun `german nouns are not treated as names`() {
        val spans = kinds("Ich habe das Auto nicht gesehen, aber die NASA schon.", language = "de")
        assertTrue(spans.none { it.first == "Auto" })
        assertTrue("NASA" to LockKind.NAME in spans)
        assertTrue("nicht" to LockKind.NEGATION in spans)
    }

    @Test
    fun `sentence-initial words without a dictionary are left alone`() {
        val spans = kinds("Hola, te veo mañana con Lucía.", language = "es")
        assertTrue(spans.none { it.first == "Hola" })
        assertTrue("Lucía" to LockKind.NAME in spans)
        assertTrue("mañana" to LockKind.DATE_TIME in spans)
    }
}

class MeaningLockVerifierTest {

    private val extractor = ProtectedSpanExtractor()

    private fun check(original: String, output: String, source: String = "en", target: String = source): LockReport {
        val settings = LockSettings()
        val spans = extractor.extract(original, source, settings)
        return MeaningLockVerifier.verify(original, output, spans, source, target, settings)
    }

    @Test
    fun `passes when protected values survive a rewrite`() {
        val report = check(
            "so can u pay Maria the \$40 by Friday? its not urgent",
            "Could you pay Maria the \$40 by Friday? It's not urgent.",
        )
        assertTrue(report.passed, report.issues.toString())
        assertTrue(report.outputMarks.isNotEmpty())
    }

    @Test
    fun `flags a changed name and amount`() {
        val report = check("Pay Maria \$40 on Friday.", "Pay Marie \$45 on Friday.")
        val missing = report.issues.filter { it.reason == LockIssue.Reason.MISSING }.map { it.originalText }
        assertEquals(listOf("Maria", "\$40"), missing)
    }

    @Test
    fun `flags negation removed and added`() {
        val removed = check("I can't make it tonight.", "I can make it tonight.")
        assertEquals(LockIssue.Reason.NEGATION_REMOVED, removed.issues.single().reason)
        val added = check("Please send it today.", "Please don't send it today.")
        assertEquals(LockIssue.Reason.NEGATION_ADDED, added.issues.single().reason)
    }

    @Test
    fun `apostrophe-free contractions count as negation`() {
        assertTrue(check("i dont need the slides", "I don't need the slides.").passed)
    }

    @Test
    fun `translation keeps digits, weekdays and negation across languages`() {
        val report = check(
            "I won't pay more than 3.50 on Friday, Maria.",
            "No pagaré más de 3,50 el viernes, Maria.",
            source = "en", target = "es",
        )
        assertTrue(report.passed, report.issues.toString())
    }

    @Test
    fun `translation that drops a weekday is flagged`() {
        val report = check("See you Friday.", "Nos vemos el sábado.", source = "en", target = "es")
        assertEquals("Friday", report.issues.single().originalText)
    }

    @Test
    fun `each occurrence of a repeated number must survive`() {
        val report = check("Order 2 now and 2 later.", "Order 2 now and some later.")
        assertEquals(1, report.issues.size)
    }
}
