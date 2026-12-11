package ai.intentkey.core.text

/** One run of a word-level diff between an original text and a revision. */
data class DiffSegment(val type: Type, val text: String) {
    enum class Type { EQUAL, INSERTED, REMOVED }
}

data class DiffResult(val segments: List<DiffSegment>) {

    /** Segments for rendering the revision: unchanged text plus insertions. */
    val revisionView: List<DiffSegment> get() = segments.filter { it.type != DiffSegment.Type.REMOVED }

    /** Segments for rendering the original: unchanged text plus removals. */
    val originalView: List<DiffSegment> get() = segments.filter { it.type != DiffSegment.Type.INSERTED }

    val hasChanges: Boolean get() = segments.any { it.type != DiffSegment.Type.EQUAL && it.text.isNotBlank() }

    /** Pairs of removed → inserted words, used for screen-reader summaries of what changed. */
    fun changeSummary(maxItems: Int = 5): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>()
        var i = 0
        while (i < segments.size && result.size < maxItems) {
            val segment = segments[i]
            if (segment.type == DiffSegment.Type.EQUAL) { i++; continue }
            var removed = ""
            var inserted = ""
            while (i < segments.size && segments[i].type != DiffSegment.Type.EQUAL) {
                if (segments[i].type == DiffSegment.Type.REMOVED) removed += segments[i].text
                else inserted += segments[i].text
                i++
            }
            if (removed.isNotBlank() || inserted.isNotBlank()) result += removed.trim() to inserted.trim()
        }
        return result
    }
}

/** Word-level diff (LCS over word, space and punctuation tokens) for highlighting changed spans. */
object WordDiff {

    private const val MAX_CELLS = 400_000

    fun diff(original: String, revision: String): DiffResult {
        val a = tokenize(original)
        val b = tokenize(revision)
        if (a.size.toLong() * b.size > MAX_CELLS) {
            // Too large to diff cheaply: show the whole text as replaced rather than a wrong alignment.
            return DiffResult(
                listOfNotNull(
                    original.takeIf { it.isNotEmpty() }?.let { DiffSegment(DiffSegment.Type.REMOVED, it) },
                    revision.takeIf { it.isNotEmpty() }?.let { DiffSegment(DiffSegment.Type.INSERTED, it) },
                ),
            )
        }
        val n = a.size
        val m = b.size
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
            }
        }
        val raw = ArrayList<DiffSegment>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { raw += DiffSegment(DiffSegment.Type.EQUAL, a[i]); i++; j++ }
                lcs[i + 1][j] >= lcs[i][j + 1] -> { raw += DiffSegment(DiffSegment.Type.REMOVED, a[i]); i++ }
                else -> { raw += DiffSegment(DiffSegment.Type.INSERTED, b[j]); j++ }
            }
        }
        while (i < n) raw += DiffSegment(DiffSegment.Type.REMOVED, a[i++])
        while (j < m) raw += DiffSegment(DiffSegment.Type.INSERTED, b[j++])
        return DiffResult(merge(absorbLoneSpaces(raw)))
    }

    /**
     * A single unchanged space between two changed runs reads as noise ("~~a~~ ~~b~~" vs "a b"),
     * so it is folded into the surrounding change on both sides.
     */
    private fun absorbLoneSpaces(segments: List<DiffSegment>): List<DiffSegment> {
        val result = ArrayList<DiffSegment>(segments.size)
        for ((index, segment) in segments.withIndex()) {
            val prev = segments.getOrNull(index - 1)
            val next = segments.getOrNull(index + 1)
            val isLoneSpace = segment.type == DiffSegment.Type.EQUAL && segment.text.isBlank()
            if (isLoneSpace && prev != null && next != null &&
                prev.type != DiffSegment.Type.EQUAL && next.type != DiffSegment.Type.EQUAL
            ) {
                result += DiffSegment(DiffSegment.Type.REMOVED, segment.text)
                result += DiffSegment(DiffSegment.Type.INSERTED, segment.text)
            } else {
                result += segment
            }
        }
        // Keep removals before insertions inside each changed run so the views read naturally.
        val ordered = ArrayList<DiffSegment>(result.size)
        var k = 0
        while (k < result.size) {
            if (result[k].type == DiffSegment.Type.EQUAL) { ordered += result[k]; k++; continue }
            val removed = ArrayList<DiffSegment>()
            val inserted = ArrayList<DiffSegment>()
            while (k < result.size && result[k].type != DiffSegment.Type.EQUAL) {
                if (result[k].type == DiffSegment.Type.REMOVED) removed += result[k] else inserted += result[k]
                k++
            }
            ordered += removed
            ordered += inserted
        }
        return ordered
    }

    private fun merge(segments: List<DiffSegment>): List<DiffSegment> {
        val merged = ArrayList<DiffSegment>()
        for (segment in segments) {
            val last = merged.lastOrNull()
            if (last != null && last.type == segment.type) {
                merged[merged.size - 1] = last.copy(text = last.text + segment.text)
            } else {
                merged += segment
            }
        }
        return merged
    }

    /** Tokens are words, whitespace runs, or single grapheme clusters of punctuation/symbols. */
    internal fun tokenize(text: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        var currentKind = -1
        for (cluster in Graphemes.clusters(text)) {
            val kind = when {
                cluster.isBlank() -> 0
                isWordCluster(cluster) -> 1
                else -> 2
            }
            if (kind == 2 || kind != currentKind) {
                if (current.isNotEmpty()) tokens += current.toString()
                current.setLength(0)
            }
            current.append(cluster)
            currentKind = kind
            if (kind == 2) {
                tokens += current.toString()
                current.setLength(0)
                currentKind = -1
            }
        }
        if (current.isNotEmpty()) tokens += current.toString()
        return tokens
    }

    private fun isWordCluster(cluster: String): Boolean {
        val first = cluster.codePointAt(0)
        return Character.isLetterOrDigit(first) || cluster == "'" || cluster == "’" || cluster == "_"
    }
}
