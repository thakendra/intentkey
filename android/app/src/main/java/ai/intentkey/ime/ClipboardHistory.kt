package ai.intentkey.ime

/**
 * Clipboard memory: what the user copied recently, kept in memory only (never written to disk) and
 * for an hour at most. The keyboard filters out sensitive copies before they get here.
 */
class ClipboardHistory(
    private val clock: () -> Long,
    private val maxItems: Int = 20,
    private val maxAgeMs: Long = 60 * 60 * 1000L,
) {
    data class Clip(val id: Long, val text: String, val atMillis: Long)

    private val items = ArrayList<Clip>()
    private var nextId = 1L

    /** Records a copy; copying the same text again moves it to the top. */
    fun add(text: String, atMillis: Long = clock()) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        items.removeAll { it.text == clean }
        items.add(0, Clip(nextId++, clean, atMillis))
        while (items.size > maxItems) items.removeAt(items.lastIndex)
    }

    /** Newest first; anything older than an hour is forgotten. */
    fun recent(): List<Clip> {
        val cutoff = clock() - maxAgeMs
        items.removeAll { it.atMillis < cutoff }
        return items.toList()
    }

    fun remove(id: Long) {
        items.removeAll { it.id == id }
    }

    fun clear() = items.clear()
}
