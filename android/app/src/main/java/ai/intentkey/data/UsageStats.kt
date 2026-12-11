package ai.intentkey.data

import ai.intentkey.core.metrics.CrashSignature
import ai.intentkey.core.metrics.UsageLedger
import ai.intentkey.core.metrics.toReport
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Usage counts on this phone (how often, never what): keyboard sessions, AI outcomes per feature,
 * setup progress and crash signatures. Kept in a small preferences file so a crash can be written
 * synchronously before the process dies. Excluded from backup like all private data.
 */
class UsageStats(context: Context, private val json: Json, private val clock: () -> LocalDate = { LocalDate.now(ZoneOffset.UTC) }) {
    private val prefs = context.getSharedPreferences("usage_stats", Context.MODE_PRIVATE)
    private val lock = Any()

    private val _ledger = MutableStateFlow(load())
    val ledger: StateFlow<UsageLedger> = _ledger

    fun appOpened() = change { it.update(today()) { d -> d.copy(appOpens = d.appOpens + 1) } }

    fun keyboardShown() = change { it.update(today()) { d -> d.copy(keyboardSessions = d.keyboardSessions + 1) } }

    /** The first key typed in a keyboard session. */
    fun typed() = change { it.update(today()) { d -> d.copy(typingSessions = d.typingSessions + 1) } }

    fun aiResult(feature: String, ok: Boolean) = change { it.ai(today(), feature, ok) }

    fun reached(step: String) = change { it.reached(step) }

    /** Counted once a day, however often Home is shown. */
    fun offerShown() = change { ledger -> ledger.update(today()) { d -> if (d.offerShown > 0) d else d.copy(offerShown = 1) } }

    fun offerTapped() = change { it.update(today()) { d -> d.copy(offerTapped = d.offerTapped + 1) } }

    /** "Not now" on the Plus card hides it for a week. */
    fun dismissOffer() = prefs.edit().putString(KEY_OFFER_HIDDEN_UNTIL, today().plusDays(7).toString()).apply()

    val offerHidden: Boolean get() = prefs.getString(KEY_OFFER_HIDDEN_UNTIL, null)?.let { it > today().toString() } ?: false

    fun markSent() = change { it.markSent(today()) }

    /** Today's report exactly as it would be sent, for "See what's shared". */
    fun previewReport(appVersion: String, enabled: Boolean, selected: Boolean) = _ledger.value.let { ledger ->
        val counts = ledger.days.firstOrNull { it.day == today().toString() } ?: ai.intentkey.core.metrics.DayCounts(today().toString())
        counts.toReport(appVersion, enabled, selected, ledger.onboardingStep)
    }

    fun today(): LocalDate = clock()

    /** Records crash signatures, then lets the default handler end the process as usual. */
    fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { change(sync = true) { it.crash(today(), CrashSignature.of(error)) } }
            previous?.uncaughtException(thread, error)
        }
    }

    /** "Delete data on this phone". */
    fun clear() = synchronized(lock) {
        prefs.edit().clear().apply()
        _ledger.value = UsageLedger()
    }

    private fun change(sync: Boolean = false, transform: (UsageLedger) -> UsageLedger) = synchronized(lock) {
        val next = transform(_ledger.value)
        if (next == _ledger.value) return@synchronized
        _ledger.value = next
        val editor = prefs.edit().putString(KEY_LEDGER, json.encodeToString(UsageLedger.serializer(), next))
        if (sync) editor.commit() else editor.apply()
    }

    private fun load(): UsageLedger =
        prefs.getString(KEY_LEDGER, null)?.let { runCatching { json.decodeFromString(UsageLedger.serializer(), it) }.getOrNull() } ?: UsageLedger()

    private companion object {
        const val KEY_LEDGER = "ledger"
        const val KEY_OFFER_HIDDEN_UNTIL = "offer_hidden_until"
    }
}
