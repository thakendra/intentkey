package ai.intentkey.core.text

import java.text.BreakIterator
import java.util.Locale

/** The text range an AI action works on, in absolute field offsets. */
data class EditScope(
    val start: Int,
    val end: Int,
    val text: String,
    val kind: Kind,
) {
    enum class Kind { SELECTION, SENTENCE, DRAFT }

    val length: Int get() = end - start
}

enum class ScopeMode { AUTO, DRAFT }

sealed interface ScopeResult {
    data class Found(val scope: EditScope) : ScopeResult
    /** Nothing to work on: the field or the current sentence is blank. */
    data object Empty : ScopeResult
    /** The scope exceeds [max] characters. The limit is stated before anything is sent. */
    data class TooLong(val length: Int, val max: Int) : ScopeResult
    /** The host app did not expose enough text to find the scope reliably. */
    data object Unreadable : ScopeResult
}

/**
 * A window of field text around the selection, as read from the editor.
 *
 * [before] and [after] may be shorter than the field when the read was capped; the matching
 * `Truncated` flags say whether more text exists beyond the window.
 */
data class TextWindow(
    val before: String,
    val selected: String,
    val after: String,
    val selectionStart: Int,
    val beforeTruncated: Boolean,
    val afterTruncated: Boolean,
)

object ScopeFinder {

    /**
     * Picks the text an action should use: the selection when there is one, otherwise the sentence
     * around the cursor ([ScopeMode.AUTO]) or the whole draft ([ScopeMode.DRAFT]).
     */
    fun find(window: TextWindow, mode: ScopeMode, maxChars: Int, locale: Locale): ScopeResult {
        if (window.selectionStart < 0) return ScopeResult.Unreadable
        if (window.selected.isNotEmpty()) {
            val (trimStart, trimEnd) = trimmedBounds(window.selected, 0, window.selected.length)
                ?: return ScopeResult.Empty
            val text = window.selected.substring(trimStart, trimEnd)
            if (text.length > maxChars) return ScopeResult.TooLong(text.length, maxChars)
            val absolute = window.selectionStart + trimStart
            return ScopeResult.Found(EditScope(absolute, absolute + text.length, text, EditScope.Kind.SELECTION))
        }

        val combined = window.before + window.after
        val cursor = window.before.length
        val base = window.selectionStart - window.before.length

        val local: Pair<Int, Int> = when (mode) {
            ScopeMode.DRAFT -> {
                if (window.beforeTruncated || window.afterTruncated) {
                    return ScopeResult.TooLong(combined.length, maxChars)
                }
                trimmedBounds(combined, 0, combined.length) ?: return ScopeResult.Empty
            }
            ScopeMode.AUTO -> sentenceAround(combined, cursor, locale) ?: return ScopeResult.Empty
        }

        val (start, end) = local
        val touchesCappedEdge = (start == 0 && window.beforeTruncated) ||
            (end == combined.length && window.afterTruncated)
        val length = end - start
        if (touchesCappedEdge || length > maxChars) return ScopeResult.TooLong(length, maxChars)
        return ScopeResult.Found(
            EditScope(base + start, base + end, combined.substring(start, end), kindFor(mode)),
        )
    }

    private fun kindFor(mode: ScopeMode) =
        if (mode == ScopeMode.DRAFT) EditScope.Kind.DRAFT else EditScope.Kind.SENTENCE

    /**
     * Finds the sentence containing [cursor], trimmed of surrounding whitespace. When the cursor sits
     * in the whitespace after a sentence (the usual position while typing), the preceding sentence wins.
     */
    internal fun sentenceAround(text: String, cursor: Int, locale: Locale): Pair<Int, Int>? {
        if (text.isBlank()) return null
        val boundaries = sortedSetOf(0, text.length)
        val iterator = BreakIterator.getSentenceInstance(locale)
        iterator.setText(text)
        var boundary = iterator.first()
        while (boundary != BreakIterator.DONE) {
            boundaries += boundary
            boundary = iterator.next()
        }
        // Casual typing often skips the capital after a full stop ("ok. see you"), which the
        // Unicode sentence rules deliberately do not split. Treat terminal punctuation plus space as a
        // boundary too.
        TERMINAL_PUNCTUATION.findAll(text).forEach { boundaries += it.range.last + 1 }
        val sentences = ArrayList<Pair<Int, Int>>()
        boundaries.zipWithNext().forEach { (start, end) -> trimmedBounds(text, start, end)?.let { sentences += it } }
        if (sentences.isEmpty()) return null
        sentences.firstOrNull { (s, e) -> cursor in s..e }?.let { return it }
        return sentences.lastOrNull { (_, e) -> e <= cursor } ?: sentences.first()
    }

    private val TERMINAL_PUNCTUATION = Regex("""[.!?…]+["'”’)\]]*\s+(?=\p{L})""")

    private fun trimmedBounds(text: String, start: Int, end: Int): Pair<Int, Int>? {
        var s = start
        var e = end
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        return if (s < e) s to e else null
    }
}
