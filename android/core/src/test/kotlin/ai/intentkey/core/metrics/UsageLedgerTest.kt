package ai.intentkey.core.metrics

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsageLedgerTest {
    private val today = LocalDate.of(2026, 10, 25)

    @Test
    fun `counts AI outcomes per feature and totals a range of days`() {
        val ledger = UsageLedger()
            .ai(today.minusDays(8), "ask", ok = true)
            .ai(today.minusDays(1), "ask", ok = true)
            .ai(today, "ask", ok = false)
            .ai(today, "reply", ok = true)
        val week = ledger.totals(today.minusDays(6))
        assertEquals(FeatureCount(ok = 1, failed = 1), week["ask"])
        assertEquals(1, week["reply"]?.total)
        assertEquals(3, ledger.totals(today.minusDays(30))["ask"]?.total)
    }

    @Test
    fun `onboarding progress only moves forward`() {
        val ledger = UsageLedger().reached("privacy").reached("how")
        assertEquals("privacy", ledger.onboardingStep)
        assertEquals("done", ledger.reached("done").onboardingStep)
    }

    @Test
    fun `sends unsent days inside the window, then only today and later`() {
        var ledger = UsageLedger()
        for (back in 0L..5L) ledger = ledger.update(today.minusDays(back)) { it.copy(keyboardSessions = 1) }
        assertEquals(listOf("2026-10-22", "2026-10-23", "2026-10-24", "2026-10-25"), ledger.pending(today).map { it.day })
        ledger = ledger.markSent(today)
        assertEquals(listOf("2026-10-25"), ledger.pending(today).map { it.day })
        assertEquals(listOf("2026-10-25", "2026-10-26"), ledger.update(today.plusDays(1)) { it.copy(appOpens = 1) }.pending(today.plusDays(1)).map { it.day })
    }

    @Test
    fun `keeps a bounded history`() {
        var ledger = UsageLedger()
        for (back in 0L until 50L) ledger = ledger.update(today.minusDays(back)) { it.copy(appOpens = 1) }
        assertEquals(UsageLedger.KEEP_DAYS, ledger.days.size)
        assertEquals(today.toString(), ledger.days.first().day)
    }

    @Test
    fun `reports only known features and valid steps`() {
        val counts = DayCounts("2026-10-25", aiActions = mapOf("ask" to FeatureCount(1, 0), "secret_feature" to FeatureCount(2, 0)))
        val report = counts.toReport("1.2.0-a-very-long-version-name", keyboardEnabled = true, keyboardSelected = false, onboardingStep = "nope")
        assertEquals(setOf("ask"), report.aiActions.keys)
        assertEquals("welcome", report.onboardingStep)
        assertEquals(20, report.appVersion.length)
    }

    @Test
    fun `crash signatures name classes and app frames but never the message`() {
        val error = IllegalStateException("user typed: my password is hunter2", RuntimeException("inner secret"))
        val signature = CrashSignature.of(error, appPackage = "ai.intentkey")
        assertTrue(signature.startsWith("java.lang.IllegalStateException ← java.lang.RuntimeException"))
        assertTrue("core.metrics.UsageLedgerTest" in signature, signature)
        assertFalse("hunter2" in signature)
        assertFalse("secret" in signature)
        val ledger = UsageLedger().crash(today, signature).crash(today, signature)
        assertEquals(2, ledger.days.single().crashes.single().count)
    }
}
