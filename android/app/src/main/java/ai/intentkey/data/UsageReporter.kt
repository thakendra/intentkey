package ai.intentkey.data

import ai.intentkey.BuildConfig
import ai.intentkey.core.action.OnlineActionsPolicy
import ai.intentkey.core.metrics.toReport
import ai.intentkey.net.TransformRepository
import ai.intentkey.ui.KeyboardSetup
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sends the daily usage counts, only when the user has turned on "Share usage counts" and their
 * organization allows online features. At most every few hours; unsent days are retried later.
 */
class UsageReporter(
    private val context: Context,
    private val stats: UsageStats,
    private val privateData: PrivateDataRepository,
    private val transforms: TransformRepository,
    private val managed: () -> ManagedConfig,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var lastAttemptMillis = 0L

    fun maybeSend() {
        scope.launch { send(force = false) }
    }

    /** Returns true when everything pending was sent (or there was nothing to send). */
    suspend fun send(force: Boolean): Boolean = mutex.withLock {
        val data = privateData.current
        if (!data.shareUsage) return false
        if (data.org?.policy?.onlineActions == OnlineActionsPolicy.DISABLED || managed().disableOnlineActions) return false
        val now = clock()
        if (!force && now - lastAttemptMillis < MIN_INTERVAL_MS) return false
        lastAttemptMillis = now

        val ledger = stats.ledger.value
        val status = KeyboardSetup.status(context)
        val reports = ledger.pending(stats.today()).map {
            it.toReport(BuildConfig.VERSION_NAME, status.enabled, status.selected, ledger.onboardingStep)
        }
        for (report in reports) {
            if (!transforms.sendDailyReport(report)) return false
        }
        stats.markSent()
        true
    }

    private companion object {
        const val MIN_INTERVAL_MS = 4 * 60 * 60 * 1000L
    }
}
