package ai.intentkey.core.text

import ai.intentkey.core.lock.CheckStatus
import ai.intentkey.core.lock.LockReport
import kotlin.math.roundToInt

enum class ChangeLevel { UNCHANGED, LIGHT, MODERATE, HEAVY }

data class SentenceChange(val sentence: String, val changedPercent: Int, val level: ChangeLevel)

/**
 * The Meaning Lock diff map: how much of each original sentence changed, as a percentage and a
 * named level so it never relies on color alone.
 */
object DiffMap {

    fun of(original: String, diff: DiffResult): List<SentenceChange> {
        val removed = BooleanArray(original.length)
        var offset = 0
        for (segment in diff.originalView) {
            if (segment.type == DiffSegment.Type.REMOVED) {
                for (i in offset until (offset + segment.text.length).coerceAtMost(original.length)) removed[i] = true
            }
            offset += segment.text.length
        }
        // Insertions next to a sentence also count as change to it.
        val insertedNear = BooleanArray(original.length + 1)
        offset = 0
        for (segment in diff.segments) {
            when (segment.type) {
                DiffSegment.Type.INSERTED -> if (segment.text.isNotBlank()) insertedNear[offset.coerceAtMost(original.length)] = true
                else -> offset += segment.text.length
            }
        }
        val result = ArrayList<SentenceChange>()
        val boundary = Regex("""[^.!?…\n]+[.!?…]*""")
        for (match in boundary.findAll(original)) {
            val sentence = match.value.trim()
            if (sentence.isEmpty()) continue
            val range = match.range
            val letters = range.count { !original[it].isWhitespace() }.coerceAtLeast(1)
            val changed = range.count { removed[it] && !original[it].isWhitespace() }
            val nearInsert = (range.first..range.last + 1).any { insertedNear[it] }
            var percent = (100.0 * changed / letters).roundToInt()
            if (percent == 0 && nearInsert) percent = 5
            result += SentenceChange(sentence, percent, levelFor(percent))
        }
        return result
    }

    fun levelFor(percent: Int) = when {
        percent == 0 -> ChangeLevel.UNCHANGED
        percent < 20 -> ChangeLevel.LIGHT
        percent < 50 -> ChangeLevel.MODERATE
        else -> ChangeLevel.HEAVY
    }
}

/**
 * A shareable "Meaning Diff" card: original, revision, what changed and what was preserved. It holds
 * only the edited text itself, never surrounding context.
 */
object MeaningDiffCard {

    fun text(
        actionLabel: String,
        original: String,
        revision: String,
        diff: DiffResult?,
        lock: LockReport,
        labels: Labels = Labels(),
    ): String = buildString {
        appendLine("${labels.title} · $actionLabel")
        appendLine()
        appendLine("${labels.before}: $original")
        appendLine("${labels.after}: $revision")
        val changes = diff?.changeSummary().orEmpty()
        if (changes.isNotEmpty()) {
            appendLine()
            appendLine("${labels.changed}:")
            changes.forEach { (from, to) ->
                appendLine(
                    when {
                        from.isEmpty() -> "  + $to"
                        to.isEmpty() -> "  − $from"
                        else -> "  $from → $to"
                    },
                )
            }
        }
        val kept = lock.checks.filter { it.status == CheckStatus.KEPT && it.span != null }.map { it.span!!.text }.distinct()
        if (kept.isNotEmpty()) {
            appendLine()
            appendLine("${labels.preserved}: ${kept.joinToString(", ")}")
        }
        lock.integrityScore?.let { appendLine("${labels.integrity}: $it/100") }
    }.trimEnd()

    data class Labels(
        val title: String = "Meaning Diff",
        val before: String = "Before",
        val after: String = "After",
        val changed: String = "Changed",
        val preserved: String = "Preserved",
        val integrity: String = "Anchor integrity",
    )
}
