package ai.intentkey.core

import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.VoiceTraits
import ai.intentkey.core.clarity.AmbiguityRadar
import ai.intentkey.core.clarity.FindingCategory
import ai.intentkey.core.layout.KeyboardLayouts
import ai.intentkey.core.local.LocalFixer
import ai.intentkey.core.local.LocalModels
import ai.intentkey.core.local.SpeechCleanup
import ai.intentkey.core.lock.CheckConfidence
import ai.intentkey.core.lock.CheckStatus
import ai.intentkey.core.lock.LockIssue
import ai.intentkey.core.lock.LockKind
import ai.intentkey.core.lock.LockSettings
import ai.intentkey.core.lock.MeaningLockVerifier
import ai.intentkey.core.lock.ProtectedSpanExtractor
import ai.intentkey.core.predict.CostModel
import ai.intentkey.core.predict.SuggestionEngine
import ai.intentkey.core.predict.WordDictionary
import ai.intentkey.core.register.CulturalRegisters
import ai.intentkey.core.shortcuts.PhraseExpander
import ai.intentkey.core.shortcuts.Shortcut
import ai.intentkey.core.situation.DraftSignals
import ai.intentkey.core.situation.SituationAdvisor
import ai.intentkey.core.snapshot.IntentSnapshot
import ai.intentkey.core.snapshot.SnapshotLocator
import ai.intentkey.core.snapshot.SnapshotPolicy
import ai.intentkey.core.text.ChangeLevel
import ai.intentkey.core.text.DiffMap
import ai.intentkey.core.text.MeaningDiffCard
import ai.intentkey.core.text.Readability
import ai.intentkey.core.text.ScriptSegmenter
import ai.intentkey.core.text.WordDiff
import ai.intentkey.core.voice.Trait
import ai.intentkey.core.voice.VoiceCalibration
import ai.intentkey.core.voice.VoiceMirror
import ai.intentkey.core.zerotrace.SealedEnvelope
import ai.intentkey.core.zerotrace.SealedResponse
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntentAnchorsTest {

    private val extractor = ProtectedSpanExtractor()

    @Test
    fun `user anchors are claimed first and weigh double`() {
        val text = "I will send the deck to Maria on Friday."
        val spans = extractor.extract(text, "en", LockSettings(), userAnchors = listOf(0..6))
        val anchor = spans.first { it.kind == LockKind.ANCHOR }
        assertEquals("I will", anchor.text)
        assertTrue(anchor.userPinned)

        val kept = MeaningLockVerifier.verify(text, "I will send Maria the deck on Friday.", spans, "en", "en", LockSettings())
        assertTrue(kept.passed)
        assertEquals(100, kept.integrityScore)

        val dropped = MeaningLockVerifier.verify(text, "I'll send Maria the deck on Friday.", spans, "en", "en", LockSettings())
        assertFalse(dropped.passed)
        val score = assertNotNull(dropped.integrityScore)
        assertTrue(score in 50..70, "score $score") // anchor (weight 2) lost out of 4 total weight
    }

    @Test
    fun `translated anchors use the declared rendering with medium confidence`() {
        val text = "I will never share it."
        val spans = extractor.extract(text, "en", LockSettings(), userAnchors = listOf(0..12))
        val report = MeaningLockVerifier.verify(
            text, "Nunca lo compartiré.", spans, "en", "es", LockSettings(),
            renderings = mapOf("I will never" to "Nunca lo compartiré"),
        )
        val check = report.checks.first { it.kind == LockKind.ANCHOR }
        assertEquals(CheckStatus.KEPT, check.status)
        assertEquals(CheckConfidence.MEDIUM, check.confidence)
    }

    @Test
    fun `an unverifiable pinned anchor in a translation needs confirmation`() {
        val text = "I promise to call."
        val spans = extractor.extract(text, "en", LockSettings.Off, userAnchors = listOf(0..8))
        val report = MeaningLockVerifier.verify(text, "Prometo llamar.", spans, "en", "es", LockSettings.Off)
        assertEquals(LockIssue.Reason.UNVERIFIED, report.issues.single().reason)
        assertEquals(50, report.integrityScore)
    }
}

class VoiceMirrorTest {

    @Test
    fun `casual profile flags formal phrases as drift`() {
        val casual = VoiceTraits(formality = 0, warmth = 3, directness = 2, brevity = 3)
        val formal = VoiceMirror.compare(casual, "Dear Sam, I would be grateful if you could kindly send the file. Regards.", "en")
        val matching = VoiceMirror.compare(casual, "hey sam, can you send the file? thanks!", "en")
        assertTrue(matching.score > formal.score, "${matching.score} vs ${formal.score}")
        assertTrue(formal.drifts.any { it.trait == Trait.FORMALITY && it.tooHigh })
        assertTrue(formal.drifts.size <= 3)
        val kept = VoiceMirror.compare(casual, "Dear Sam, I would be grateful if you could kindly send the file. Regards.", "en", kept = setOf("dear"))
        assertTrue(kept.drifts.none { it.phrase.equals("dear", ignoreCase = true) })
    }

    @Test
    fun `calibration derives traits from samples and flags sensitive ones`() {
        val traits = assertNotNull(VoiceCalibration.fromSamples(listOf("hey! thanks so much, love it", "yeah sounds great, thanks!")))
        assertTrue(traits.warmth >= 3)
        assertTrue(traits.formality <= 1)
        assertTrue(VoiceCalibration.looksSensitive("my card is 4111 1111 1111"))
        assertFalse(VoiceCalibration.looksSensitive("see you at lunch"))
        assertNull(VoiceCalibration.fromSamples(listOf("ok")))
    }
}

class AmbiguityRadarTest {

    private val today = LocalDate.of(2026, 10, 20) // A Tuesday.

    @Test
    fun `finds relative dates, bare times, vague timing and idioms`() {
        val findings = AmbiguityRadar.scan("Let's touch base next Friday at 3 and send it ASAP.", "en", today)
        val byCategory = findings.associateBy { it.category }
        val date = byCategory.getValue(FindingCategory.RELATIVE_DATE)
        assertEquals(listOf("Friday, October 23", "Friday, October 30"), date.clarifications)
        assertEquals(listOf("at 3 pm", "at 3 am"), byCategory.getValue(FindingCategory.AMBIGUOUS_TIME).clarifications)
        assertTrue(FindingCategory.VAGUE_TIMING in byCategory)
        assertEquals(listOf("talk"), byCategory.getValue(FindingCategory.IDIOM).clarifications)
    }

    @Test
    fun `numeric dates, shouting and tone risks`() {
        val findings = AmbiguityRadar.scan("Due 03/04. PLEASE READ THIS. Fine.", "en", today)
        val categories = findings.map { it.category }.toSet()
        assertTrue(FindingCategory.AMBIGUOUS_NUMERIC_DATE in categories)
        assertTrue(FindingCategory.SHOUTING in categories)
        assertTrue(FindingCategory.TONE_RISK in categories)
        assertEquals(listOf("4 March", "3 April"), findings.first { it.category == FindingCategory.AMBIGUOUS_NUMERIC_DATE }.clarifications)
    }

    @Test
    fun `clear text has no findings`() {
        assertTrue(AmbiguityRadar.scan("Please send the report by 5 pm on Friday, October 23.", "en", today).isEmpty())
    }
}

class SituationAndReadabilityTest {

    @Test
    fun `suggests fix for sloppy drafts and warmer for curt ones`() {
        assertEquals(IntentAction.FIX, SituationAdvisor.suggest(DraftSignals("i cant come tmrw sorry", unknownWords = 2)).first().action)
        assertEquals(IntentAction.WARMER, SituationAdvisor.suggest(DraftSignals("Noted.")).first().action)
        val longText = List(70) { "word" }.joinToString(" ") + "."
        assertTrue(SituationAdvisor.suggest(DraftSignals("A" + longText)).any { it.action == IntentAction.SHORTEN })
        val order = SituationAdvisor.reorder(IntentAction.defaultOrder, SituationAdvisor.suggest(DraftSignals("Noted.")))
        assertEquals(IntentAction.WARMER, order.first())
        assertEquals(IntentAction.defaultOrder.size, order.size)
    }

    @Test
    fun `reading level drops for simpler text`() {
        val hard = Readability.measure("Notwithstanding considerable organizational complexity, the implementation necessitates comprehensive evaluation.", "en")
        val easy = Readability.measure("This is hard. We need to check it well.", "en")
        assertTrue(hard.grade!! > easy.grade!!)
    }

    @Test
    fun `segments mixed languages and scripts`() {
        val segments = ScriptSegmenter.segments("Hola amigo, the meeting is at noon. नमस्ते")
        assertTrue(segments.any { it.language == "es" })
        assertTrue(segments.any { it.language == "en" })
        assertTrue(segments.any { it.script == Character.UnicodeScript.DEVANAGARI })
        assertTrue(ScriptSegmenter.isMixed("Hola amigo, the meeting is at noon."))
        val locked = ScriptSegmenter.lockedForTranslation("Hola amigo, the meeting is at noon.", "es", preserveScripts = true)
        assertTrue(locked.isNotEmpty())
    }
}

class LocalProcessingTest {

    private val engine: SuggestionEngine by lazy {
        val dictionary = File("../app/src/main/assets/dict/en.tsv").useLines { WordDictionary.parse(it) }
        SuggestionEngine(dictionary, CostModel(KeyboardLayouts.letterRows("en")))
    }

    /** The evaluation behind LocalModels' published record for on-device Fix. */
    @Test
    fun `on-device fix meets its published gate`() {
        val fixer = LocalFixer(engine)
        val cases = listOf(
            "i dont need the slides" to "I don't need the slides.",
            "can u send it" to "Can you send it.",
            "teh report is ready" to "The report is ready.",
            "im running late" to "I'm running late.",
            "thanks , see you friday" to "Thanks, see you Friday.",
            "we recieved it" to "We received it.",
            "its fine" to "Its fine.",
            "definately tomorrow" to "Definitely tomorrow.",
            "hello there!" to "Hello there!",
            "Is it ready?" to "Is it ready?",
            "pls call me" to "Please call me.",
            "i think so" to "I think so.",
            "see you monday" to "See you Monday.",
            "becuase it rained" to "Because it rained.",
            "ok. see you soon" to "Ok. See you soon.",
            "where r you" to "Where r you.",
            "the the end" to "The the end.",
            "i'll be there" to "I'll be there.",
            "thx for the help" to "Thanks for the help.",
            "good morning everyone" to "Good morning everyone.",
        )
        val started = System.nanoTime()
        val correct = cases.count { (input, expected) -> fixer.fix(input) == expected }
        val perCaseMs = (System.nanoTime() - started) / cases.size / 1_000_000.0
        val rate = correct.toDouble() / cases.size
        val record = LocalModels.capabilities.first { it.action == IntentAction.FIX }.record
        assertTrue(rate >= record.exactMatchRate, "exact match $rate < published ${record.exactMatchRate}: " + cases.filter { fixer.fix(it.first) != it.second }.map { fixer.fix(it.first) })
        assertTrue(perCaseMs <= record.p95LatencyMs, "latency $perCaseMs ms")
        assertTrue(LocalModels.available(IntentAction.FIX, "en"))
        assertFalse(LocalModels.available(IntentAction.SHORTEN, "en"))
    }

    @Test
    fun `speech cleanup removes fillers and applies spoken punctuation`() {
        assertEquals(
            "So I think we should, go tomorrow?",
            SpeechCleanup.clean("um so i think uh we should comma go go tomorrow question mark", "en"),
        )
        assertEquals("Vale, nos vemos.", SpeechCleanup.clean("eh vale, nos vemos", "es"))
    }

    @Test
    fun `phrase variables and shortcuts`() {
        val now = ZonedDateTime.of(2026, 10, 20, 9, 30, 0, 0, ZoneId.of("UTC"))
        val expansion = PhraseExpander.expand("Hi {cursor}, see you {day}.", now, Locale.ENGLISH)
        assertEquals("Hi , see you Tuesday.", expansion.text)
        assertEquals(3, expansion.cursor)
        assertEquals("On my way", PhraseExpander.matchShortcut("omw", listOf(Shortcut("omw", "On my way")))?.expansion)
        assertFalse(PhraseExpander.isValidTrigger("two words"))
    }
}

class DiffMapAndSnapshotTest {

    @Test
    fun `diff map rates each sentence`() {
        val original = "Hello team. can u send the deck by friday?"
        val revised = "Hello team. Could you please send the presentation by Friday?"
        val map = DiffMap.of(original, WordDiff.diff(original, revised))
        assertEquals(ChangeLevel.UNCHANGED, map[0].level)
        assertTrue(map[1].level == ChangeLevel.MODERATE || map[1].level == ChangeLevel.HEAVY)
    }

    @Test
    fun `meaning diff card lists changes and preserved values`() {
        val original = "Pay Maria $40 tomorrow"
        val revised = "Please pay Maria $40 tomorrow."
        val spans = ProtectedSpanExtractor().extract(original, "en", LockSettings())
        val report = MeaningLockVerifier.verify(original, revised, spans, "en", "en", LockSettings())
        val card = MeaningDiffCard.text("Warmer", original, revised, WordDiff.diff(original, revised), report)
        assertTrue("Preserved: Maria, $40, tomorrow" in card, card)
        assertTrue("Pay → Please pay" in card, card)
        assertTrue("Anchor integrity: 100/100" in card, card)
    }

    @Test
    fun `snapshots expire and are located near the cursor`() {
        val now = 10_000_000L
        val fresh = IntentSnapshot("a", now - 1000, "pkg", "fix", "i dont", "I don't")
        val old = fresh.copy(id = "b", createdAtMillis = now - SnapshotPolicy.TTL_MILLIS - 1)
        assertEquals(listOf("a"), SnapshotPolicy.prune(listOf(old, fresh), now).map { it.id })
        // Field "x I don't y I don't z", cursor at end (21).
        val range = SnapshotLocator.locate(before = "x I don't y I don't z", after = "", selectionStart = 21, inserted = "I don't")
        assertEquals(12 until 19, range)
    }
}

class ZeroTraceTest {

    // Generated by backend/src/zeroTrace.ts with fixed keys: Kotlin and Node must agree byte for byte.
    private val serverPublicKey = "BFZd8IRo3gdb3nbpiytzkMnGhe_hBak5O2aKxmZiLxi752JubIQ0GyXaOYQ5U6Y4APm1XqxFn2UOVly4sGrHOfs"
    private val ephemeralScalar = "0a1b2c3d4e5f60718293a4b5c6d7e8f9a0b1c2d3e4f5061728394a5b6c7d8e9f"
    private val ephemeralPublic = "BBc0_anNl3UV4XeU4fKPiSwRJqPKBvZyO4QF2BrccYQsz2wX0EUERLgg44Ylx3LtrjfEmWy0emoA0ohlD6_F_B8"

    @Test
    fun `sealing matches the server test vector`() {
        val envelope = SealedEnvelope.fromEphemeralScalar(ephemeralScalar, SealedEnvelope.unb64(ephemeralPublic), serverPublicKey)
        val sealed = envelope.sealRequest("5VLaYHknT_gTXu4O", """{"hello":"world"}""".toByteArray(), iv = SealedEnvelope.unb64("AAECAwQFBgcICQoL"))
        assertEquals(ephemeralPublic, sealed.epk)
        assertEquals("w4pto4UKtrTqBcm2tgFisSYziQaTbKMMK64-2kBZUJuT", sealed.ct)
        val response = envelope.openResponse(SealedResponse("CwoJCAcGBQQDAgEA", "VfZ6Sq416dSQBQt6yVBLt-Oh55TyEjuXoiY2t40"))
        assertEquals("""{"text":"ok"}""", String(response))
    }

    @Test
    fun `fresh envelopes use new keys and ivs`() {
        val a = SealedEnvelope.create(serverPublicKey).sealRequest("k", "same".toByteArray())
        val b = SealedEnvelope.create(serverPublicKey).sealRequest("k", "same".toByteArray())
        assertTrue(a.epk != b.epk && a.ct != b.ct && a.iv != b.iv)
    }
}

class RegisterTest {
    @Test
    fun `registers appear only for supported languages`() {
        assertTrue(CulturalRegisters.forLanguage("es", listOf("en", "es")).any { it.id == "es.usted" })
        assertTrue(CulturalRegisters.forLanguage("ja", listOf("en", "es")).isEmpty())
        assertEquals("Usted", CulturalRegisters.byId("es.usted")?.label)
    }
}
