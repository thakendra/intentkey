package ai.intentkey.core.text

import java.text.BreakIterator

/**
 * Grapheme-cluster helpers. Cursor movement, deletion and insertion must operate on user-perceived
 * characters (emoji ZWJ sequences, flags, combining marks), never on raw UTF-16 units.
 */
object Graphemes {

    /** Length in UTF-16 units of the last grapheme cluster of [text], or 0 when [text] is empty. */
    fun lastClusterLength(text: CharSequence): Int {
        if (text.isEmpty()) return 0
        val iterator = BreakIterator.getCharacterInstance()
        val value = text.toString()
        iterator.setText(value)
        val end = iterator.last()
        val start = iterator.previous()
        return if (start == BreakIterator.DONE) value.length else end - start
    }

    /** Splits [text] into grapheme clusters. */
    fun clusters(text: CharSequence): List<String> {
        if (text.isEmpty()) return emptyList()
        val value = text.toString()
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(value)
        val result = ArrayList<String>(value.length)
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            result += value.substring(start, end)
            start = end
            end = iterator.next()
        }
        return result
    }

    fun count(text: CharSequence): Int = clusters(text).size

    /** Removes the last grapheme cluster of [text]. */
    fun dropLast(text: CharSequence): String {
        val length = lastClusterLength(text)
        return text.subSequence(0, text.length - length).toString()
    }
}
