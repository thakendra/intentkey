package ai.intentkey.core.text

/**
 * Verifies that an absolute text range still holds the expected text before IntentKey replaces it.
 *
 * Editors only expose text relative to the selection, so a range is read as
 * `before-cursor + selected + after-cursor` and cut out of that window. Any short read means the
 * text changed or the host limited access; both cases are treated as stale.
 */
object RangeGuard {

    data class ReadPlan(val beforeChars: Int, val afterChars: Int, val windowStart: Int)

    fun plan(start: Int, end: Int, selectionStart: Int, selectionEnd: Int): ReadPlan? {
        if (start < 0 || end < start || selectionStart < 0 || selectionEnd < selectionStart) return null
        val windowStart = minOf(start, selectionStart)
        val windowEnd = maxOf(end, selectionEnd)
        return ReadPlan(
            beforeChars = selectionStart - windowStart,
            afterChars = windowEnd - selectionEnd,
            windowStart = windowStart,
        )
    }

    /** Returns the text currently at [start, end), or null when it cannot be read reliably. */
    fun read(
        plan: ReadPlan,
        start: Int,
        end: Int,
        selectionStart: Int,
        selectionEnd: Int,
        before: CharSequence?,
        selected: CharSequence?,
        after: CharSequence?,
    ): String? {
        val selectedLength = selectionEnd - selectionStart
        val beforeText = before?.toString() ?: return null
        val selectedText = (selected?.toString() ?: if (selectedLength == 0) "" else return null)
        val afterText = after?.toString() ?: return null
        if (beforeText.length < plan.beforeChars) return null
        if (selectedText.length != selectedLength) return null
        if (afterText.length < plan.afterChars) return null
        val window = beforeText.takeLast(plan.beforeChars) + selectedText + afterText.take(plan.afterChars)
        val from = start - plan.windowStart
        val to = end - plan.windowStart
        if (from < 0 || to > window.length) return null
        return window.substring(from, to)
    }
}

/** What IntentKey recorded when a preview was requested, used to reject stale replacements. */
data class ContextSnapshot(
    val start: Int,
    val end: Int,
    val original: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

/** A completed insertion that can be reverted while the inserted text is still in place. */
data class InsertionRecord(
    val start: Int,
    val inserted: String,
    val replaced: String,
)
