package ai.intentkey.core.metrics

import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Online features the service counts; anything else is never reported. */
val REPORTED_FEATURES = setOf(
    "fix", "clarify", "shorten", "warmer", "direct", "formal", "simplify", "translate", "clarity", "tone", "cleanup", "transliterate",
    "reply", "compose", "ask", "plan", "research", "study", "image_ask", "image_generate", "theme",
)

/** Setup screens in order; the furthest one reached is reported, so drop-off shows per step. */
val ONBOARDING_STEPS = listOf("welcome", "how", "languages", "voice", "privacy", "enable", "test", "done")

@Serializable
data class FeatureCount(val ok: Int = 0, val failed: Int = 0) {
    val total: Int get() = ok + failed
    operator fun plus(other: FeatureCount) = FeatureCount(ok + other.ok, failed + other.failed)
}

@Serializable
data class CrashCount(val signature: String, val count: Int)

/** One day's counts (UTC, like the service's daily allowance). Never text: only how often things happened. */
@Serializable
data class DayCounts(
    val day: String,
    val appOpens: Int = 0,
    /** Times the keyboard was shown in any app. */
    val keyboardSessions: Int = 0,
    /** Keyboard sessions with at least one key typed: real keyboard use, not a glance. */
    val typingSessions: Int = 0,
    val aiActions: Map<String, FeatureCount> = emptyMap(),
    val offerShown: Int = 0,
    val offerTapped: Int = 0,
    val crashes: List<CrashCount> = emptyList(),
)

/** The daily report the app sends when the user shares usage counts; mirrors the service's schema. */
@Serializable
data class DailyReport(
    val day: String,
    val appVersion: String,
    val keyboardEnabled: Boolean,
    val keyboardSelected: Boolean,
    val onboardingStep: String,
    val appOpens: Int,
    val keyboardSessions: Int,
    val typingSessions: Int,
    val aiActions: Map<String, FeatureCount>,
    val offerShown: Int,
    val offerTapped: Int,
    val crashes: List<CrashCount>,
)

/**
 * Usage counts kept on the phone. They power "Your AI usage" and, only if the user opts in, a daily
 * report of numbers to help fix setup drop-off and crashes.
 */
@Serializable
data class UsageLedger(
    /** Newest first, at most [KEEP_DAYS]. */
    val days: List<DayCounts> = emptyList(),
    val onboardingStep: String = ONBOARDING_STEPS.first(),
    /** The last day sent in full; later days (including today, which is still changing) are sent again. */
    val sentThrough: String? = null,
) {
    fun update(day: LocalDate, change: (DayCounts) -> DayCounts): UsageLedger {
        val key = day.toString()
        val current = days.firstOrNull { it.day == key } ?: DayCounts(key)
        val updated = (listOf(change(current)) + days.filter { it.day != key }).sortedByDescending { it.day }
        return copy(days = updated.take(KEEP_DAYS))
    }

    fun ai(day: LocalDate, feature: String, ok: Boolean) = update(day) {
        val count = it.aiActions[feature] ?: FeatureCount()
        it.copy(aiActions = it.aiActions + (feature to if (ok) count.copy(ok = count.ok + 1) else count.copy(failed = count.failed + 1)))
    }

    fun crash(day: LocalDate, signature: String) = update(day) { counts ->
        val existing = counts.crashes.firstOrNull { it.signature == signature }
        val others = counts.crashes.filter { it.signature != signature }
        counts.copy(crashes = (listOf(CrashCount(signature, (existing?.count ?: 0) + 1)) + others).take(MAX_CRASHES))
    }

    /** Moves forward only: revisiting an earlier setup screen doesn't undo progress. */
    fun reached(step: String): UsageLedger {
        val index = ONBOARDING_STEPS.indexOf(step)
        return if (index > ONBOARDING_STEPS.indexOf(onboardingStep)) copy(onboardingStep = step) else this
    }

    /** Per-feature totals from [from] onwards. */
    fun totals(from: LocalDate): Map<String, FeatureCount> {
        val start = from.toString()
        return days.filter { it.day >= start }
            .flatMap { it.aiActions.entries }
            .groupBy({ it.key }, { it.value })
            .mapValues { (_, counts) -> counts.reduce(FeatureCount::plus) }
    }

    /** Days to send: after [sentThrough] and inside the service's window, oldest first. */
    fun pending(today: LocalDate): List<DayCounts> {
        val earliest = today.minusDays(REPORT_WINDOW_DAYS).toString()
        return days.filter { it.day >= earliest && it.day <= today.toString() && (sentThrough == null || it.day > sentThrough) }.sortedBy { it.day }
    }

    fun markSent(today: LocalDate) = copy(sentThrough = today.minusDays(1).toString())

    companion object {
        const val KEEP_DAYS = 35
        const val MAX_CRASHES = 20
        /** The service accepts reports up to this many days old. */
        const val REPORT_WINDOW_DAYS = 3L
    }
}

fun DayCounts.toReport(appVersion: String, keyboardEnabled: Boolean, keyboardSelected: Boolean, onboardingStep: String) = DailyReport(
    day = day,
    appVersion = appVersion.take(20),
    keyboardEnabled = keyboardEnabled,
    keyboardSelected = keyboardSelected,
    onboardingStep = onboardingStep.takeIf { it in ONBOARDING_STEPS } ?: ONBOARDING_STEPS.first(),
    appOpens = appOpens,
    keyboardSessions = keyboardSessions,
    typingSessions = typingSessions,
    aiActions = aiActions.filterKeys { it in REPORTED_FEATURES },
    offerShown = offerShown,
    offerTapped = offerTapped,
    crashes = crashes.map { it.copy(signature = it.signature.take(400), count = it.count.coerceIn(1, 1000)) },
)

/**
 * A crash's fingerprint: the exception classes and the app's own stack frames, never the message
 * (messages can contain text the user typed).
 */
object CrashSignature {
    fun of(error: Throwable, appPackage: String = "ai.intentkey", maxFrames: Int = 4): String {
        val classes = generateSequence(error) { it.cause }.take(3).map { it.javaClass.name }.toList()
        val frames = generateSequence(error) { it.cause }
            .flatMap { it.stackTrace.asSequence() }
            .filter { it.className.startsWith(appPackage) }
            .take(maxFrames)
            .map { "${it.className.removePrefix("$appPackage.")}.${it.methodName}:${it.lineNumber}" }
            .toList()
        return (classes.joinToString(" ← ") + if (frames.isEmpty()) "" else " @ " + frames.joinToString(" < ")).take(400)
    }
}
