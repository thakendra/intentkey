package ai.intentkey.core.predict

import java.util.PriorityQueue

/**
 * A compact trie over normalized word keys (lower case, apostrophes removed) with frequencies.
 *
 * Nodes live in parallel arrays (first-child / next-sibling) so a 100k-word list stays a few MB.
 * Each terminal node keeps the display forms that share its key, e.g. "dont" → ["don't"],
 * "its" → ["its", "it's"], so apostrophes and capitalization can be restored on correction.
 */
class WordDictionary private constructor(
    private val chars: CharArray,
    private val firstChild: IntArray,
    private val nextSibling: IntArray,
    private val terminal: IntArray,
    private val maxFreq: IntArray,
    private val displays: Array<Array<String>>,
    private val displayFreqs: Array<IntArray>,
    val wordCount: Int,
) {

    data class Entry(val display: String, val frequency: Int)

    fun entries(key: String): List<Entry> {
        val node = find(key)
        if (node < 0) return emptyList()
        return entriesAt(node)
    }

    fun contains(word: String): Boolean = entries(normalize(word)).isNotEmpty()

    /** Top completions of [prefixKey] (a normalized key) by frequency. */
    fun completions(prefixKey: String, limit: Int): List<Entry> {
        val start = find(prefixKey)
        if (start < 0) return emptyList()
        return topEntriesUnder(start, limit)
    }

    /**
     * Weighted Damerau-Levenshtein search. Calls [onWord] for each word key within [maxCost] of
     * [inputKey], and [onPrefix] for nodes whose prefix is within [prefixMaxCost] (used for
     * completions of a mistyped prefix).
     */
    fun fuzzy(
        inputKey: String,
        maxCost: Float,
        costs: CostModel,
        prefixMaxCost: Float = -1f,
        onPrefix: ((node: Int, cost: Float) -> Unit)? = null,
        onWord: (entries: List<Entry>, cost: Float) -> Unit,
    ) {
        val n = inputKey.length
        if (n == 0 || n > MAX_DEPTH) return
        val maxDepth = minOf(MAX_DEPTH, n + (maxOf(maxCost, prefixMaxCost) / costs.cheapestMissing).toInt() + 1)
        val rows = Array(maxDepth + 1) { FloatArray(n + 1) }
        val path = CharArray(maxDepth + 1)
        rows[0][0] = 0f
        for (i in 1..n) rows[0][i] = rows[0][i - 1] + costs.extra(inputKey[i - 1], inputKey.getOrNull(i - 2), null)

        fun visit(node: Int, depth: Int) {
            val c = chars[node]
            path[depth - 1] = c
            val prev = rows[depth - 1]
            val cur = rows[depth]
            val previousWordChar = if (depth > 1) path[depth - 2] else null
            val missingCost = costs.missing(c, previousWordChar)
            cur[0] = prev[0] + missingCost
            var rowMin = cur[0]
            for (i in 1..n) {
                val typed = inputKey[i - 1]
                var value = prev[i - 1] + costs.substitute(typed, c)
                val extra = cur[i - 1] + costs.extra(typed, inputKey.getOrNull(i - 2), c)
                if (extra < value) value = extra
                val missing = prev[i] + missingCost
                if (missing < value) value = missing
                if (i > 1 && depth > 1 && typed == path[depth - 2] && inputKey[i - 2] == c) {
                    val transposed = rows[depth - 2][i - 2] + costs.transpose
                    if (transposed < value) value = transposed
                }
                cur[i] = value
                if (value < rowMin) rowMin = value
            }
            if (rowMin > maxCost && rowMin > prefixMaxCost) return
            val total = cur[n]
            if (total <= maxCost && terminal[node] >= 0) onWord(entriesAt(node), total)
            if (onPrefix != null && total <= prefixMaxCost) onPrefix(node, total)
            if (depth >= maxDepth) return
            var child = firstChild[node]
            while (child >= 0) {
                visit(child, depth + 1)
                child = nextSibling[child]
            }
        }

        var child = firstChild[ROOT]
        while (child >= 0) {
            visit(child, 1)
            child = nextSibling[child]
        }
    }

    /**
     * Best-first walk: subtrees are queued by their highest frequency and words by their own, so
     * words come out in descending frequency without visiting the whole subtree.
     */
    internal fun topEntriesUnder(node: Int, limit: Int): List<Entry> {
        data class Item(val node: Int, val isWord: Boolean, val priority: Int)
        val result = ArrayList<Entry>(limit)
        val queue = PriorityQueue<Item>(32) { a, b -> b.priority.compareTo(a.priority) }
        queue += Item(node, isWord = false, priority = maxFreq[node])
        while (queue.isNotEmpty() && result.size < limit) {
            val item = queue.poll()
            if (item.isWord) {
                result += entriesAt(item.node).sortedByDescending { it.frequency }
                continue
            }
            if (terminal[item.node] >= 0) {
                queue += Item(item.node, isWord = true, priority = displayFreqs[terminal[item.node]].max())
            }
            var child = firstChild[item.node]
            while (child >= 0) {
                queue += Item(child, isWord = false, priority = maxFreq[child])
                child = nextSibling[child]
            }
        }
        return result.take(limit)
    }

    internal fun entriesAt(node: Int): List<Entry> {
        val index = terminal[node]
        if (index < 0) return emptyList()
        val words = displays[index]
        val freqs = displayFreqs[index]
        return words.indices.map { Entry(words[it], freqs[it]) }
    }

    private fun find(key: String): Int {
        var node = ROOT
        for (ch in key) {
            var child = firstChild[node]
            while (child >= 0 && chars[child] != ch) child = nextSibling[child]
            if (child < 0) return -1
            node = child
        }
        return node
    }

    companion object {
        private const val ROOT = 0
        const val MAX_DEPTH = 40

        /** Lower-cases and strips apostrophes so "Don't", "dont" and "don’t" share a key. */
        fun normalize(word: String): String {
            val builder = StringBuilder(word.length)
            for (ch in word) {
                if (ch == '\'' || ch == '’') continue
                builder.append(ch.lowercaseChar())
            }
            return builder.toString()
        }

        /** Parses `word<TAB>frequency` lines. Blank lines and `#` comments are skipped. */
        fun parse(lines: Sequence<String>): WordDictionary = build(
            lines.mapNotNull { line ->
                if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
                val tab = line.indexOf('\t')
                if (tab <= 0) line.trim() to 1
                else line.substring(0, tab) to (line.substring(tab + 1).trim().toIntOrNull() ?: 1)
            },
        )

        fun build(words: Sequence<Pair<String, Int>>): WordDictionary {
            val chars = CharList()
            val firstChild = IntList()
            val nextSibling = IntList()
            val terminal = IntList()
            val displayLists = ArrayList<MutableList<String>>()
            val freqLists = ArrayList<MutableList<Int>>()

            fun newNode(ch: Char): Int {
                chars.add(ch); firstChild.add(-1); nextSibling.add(-1); terminal.add(-1)
                return chars.size - 1
            }
            newNode('\u0000')
            var count = 0
            for ((display, frequency) in words) {
                val key = normalize(display)
                if (key.isEmpty() || key.length > MAX_DEPTH) continue
                var node = ROOT
                for (ch in key) {
                    var child = firstChild[node]
                    while (child >= 0 && chars[child] != ch) child = nextSibling[child]
                    if (child < 0) {
                        child = newNode(ch)
                        nextSibling[child] = firstChild[node]
                        firstChild[node] = child
                    }
                    node = child
                }
                if (terminal[node] < 0) {
                    terminal[node] = displayLists.size
                    displayLists.add(mutableListOf())
                    freqLists.add(mutableListOf())
                }
                val slot = terminal[node]
                val existing = displayLists[slot].indexOf(display)
                if (existing >= 0) {
                    freqLists[slot][existing] = maxOf(freqLists[slot][existing], frequency)
                } else {
                    displayLists[slot] += display
                    freqLists[slot] += frequency
                    count++
                }
            }

            val size = chars.size
            val terminalArray = terminal.toArray()
            val displays = Array(displayLists.size) { displayLists[it].toTypedArray() }
            val displayFreqs = Array(freqLists.size) { freqLists[it].toIntArray() }
            val firstChildArray = firstChild.toArray()
            val nextSiblingArray = nextSibling.toArray()
            val maxFreq = IntArray(size)
            // Children always have higher indices than parents, so a reverse sweep is post-order.
            for (node in size - 1 downTo 0) {
                var best = if (terminalArray[node] >= 0) displayFreqs[terminalArray[node]].max() else 0
                var child = firstChildArray[node]
                while (child >= 0) {
                    if (maxFreq[child] > best) best = maxFreq[child]
                    child = nextSiblingArray[child]
                }
                maxFreq[node] = best
            }
            return WordDictionary(
                chars.toArray(), firstChildArray, nextSiblingArray, terminalArray, maxFreq,
                displays, displayFreqs, count,
            )
        }
    }

    private class IntList {
        private var data = IntArray(1024)
        var size = 0; private set
        fun add(value: Int) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }
        operator fun get(index: Int) = data[index]
        operator fun set(index: Int, value: Int) { data[index] = value }
        fun toArray(): IntArray = data.copyOf(size)
    }

    private class CharList {
        private var data = CharArray(1024)
        var size = 0; private set
        fun add(value: Char) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }
        operator fun get(index: Int) = data[index]
        fun toArray(): CharArray = data.copyOf(size)
    }
}
