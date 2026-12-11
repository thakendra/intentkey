package ai.intentkey.core.predict

import java.text.Normalizer
import kotlin.math.abs

/**
 * Edit costs for typo correction. Errors between neighbouring keys, doubled presses and swapped
 * letters are cheap; unrelated letters are expensive. Accent-only differences are almost free so
 * "cafe" can become "café".
 */
class CostModel(letterRows: List<String>) {

    private val neighbours: Map<Char, Set<Char>> = buildNeighbours(letterRows)

    val transpose = 0.6f
    val minMissing = 0.9f
    /** Lowest possible cost of any missing character, used to bound search depth. */
    val cheapestMissing = 0.3f

    fun substitute(typed: Char, wanted: Char): Float = when {
        typed == wanted -> 0f
        baseLetter(typed) == baseLetter(wanted) -> 0.1f
        neighbours[typed]?.contains(wanted) == true -> 0.55f
        else -> 1f
    }

    /** Cost of a typed character that is not in the word. */
    fun extra(typed: Char, previousTyped: Char?, wantedNearby: Char?): Float = when {
        typed == previousTyped -> 0.45f
        wantedNearby != null && neighbours[typed]?.contains(wantedNearby) == true -> 0.6f
        previousTyped != null && neighbours[typed]?.contains(previousTyped) == true -> 0.6f
        else -> 0.85f
    }

    /** Cost of a word character the user did not type. A dropped double letter ("helo") is cheap. */
    fun missing(wanted: Char, previousWanted: Char?): Float =
        if (wanted == previousWanted) 0.3f else minMissing

    private fun baseLetter(ch: Char): Char {
        val decomposed = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
        return decomposed.firstOrNull { Character.getType(it) != Character.NON_SPACING_MARK.toInt() } ?: ch
    }

    private fun buildNeighbours(rows: List<String>): Map<Char, Set<Char>> {
        // Approximate staggered positions: each row is shifted half a key from the one above.
        data class Pos(val x: Float, val y: Int)
        val positions = HashMap<Char, Pos>()
        rows.forEachIndexed { y, row ->
            val offset = y * 0.5f
            row.forEachIndexed { x, ch -> positions[ch] = Pos(x + offset, y) }
        }
        val result = HashMap<Char, MutableSet<Char>>()
        for ((a, pa) in positions) {
            for ((b, pb) in positions) {
                if (a == b) continue
                if (abs(pa.y - pb.y) <= 1 && abs(pa.x - pb.x) <= 1.1f) result.getOrPut(a) { HashSet() } += b
            }
        }
        return result
    }
}
