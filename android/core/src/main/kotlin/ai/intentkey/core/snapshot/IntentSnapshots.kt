package ai.intentkey.core.snapshot

import kotlinx.serialization.Serializable

/**
 * Intent Recovery: what was in the field before an AI insertion, with the anchors and voice profile
 * that applied, so the user can restore both the text and the intent behind it later. Snapshots are
 * local and expire; Zero-Trace snapshots are kept in memory only.
 */
@Serializable
data class IntentSnapshot(
    val id: String,
    val createdAtMillis: Long,
    val packageName: String,
    val action: String,
    val original: String,
    val inserted: String,
    val anchors: List<String> = emptyList(),
    val voiceProfileId: String? = null,
    val registerId: String? = null,
    val zeroTrace: Boolean = false,
)

object SnapshotPolicy {
    const val TTL_MILLIS: Long = 24L * 60 * 60 * 1000
    const val MAX_SNAPSHOTS = 20

    fun prune(snapshots: List<IntentSnapshot>, nowMillis: Long): List<IntentSnapshot> =
        snapshots.filter { nowMillis - it.createdAtMillis < TTL_MILLIS }
            .sortedByDescending { it.createdAtMillis }
            .take(MAX_SNAPSHOTS)
}

/**
 * Finds the inserted text near the cursor so it can be replaced by the original. Searches the window
 * read around the cursor and prefers the occurrence closest to it; returns absolute offsets.
 */
object SnapshotLocator {
    fun locate(before: String, after: String, selectionStart: Int, inserted: String): IntRange? {
        if (inserted.isEmpty() || selectionStart < 0) return null
        val window = before + after
        val cursor = before.length
        var best: Int? = null
        var index = window.indexOf(inserted)
        while (index >= 0) {
            val distance = minOf(kotlin.math.abs(index - cursor), kotlin.math.abs(index + inserted.length - cursor))
            if (best == null || distance < minOf(kotlin.math.abs(best - cursor), kotlin.math.abs(best + inserted.length - cursor))) best = index
            index = window.indexOf(inserted, index + 1)
        }
        val local = best ?: return null
        val absolute = selectionStart - before.length + local
        return absolute until absolute + inserted.length
    }
}
