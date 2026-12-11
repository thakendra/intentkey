package ai.intentkey.core.study

import kotlinx.serialization.Serializable

/** A flashcard saved on the phone, with its Leitner box (1 = new or missed, 5 = well known). */
@Serializable
data class DeckCard(val front: String, val back: String, val box: Int = 1, val dueAtMillis: Long = 0)

@Serializable
data class StudyDeck(val id: String, val title: String, val createdAtMillis: Long, val cards: List<DeckCard>) {
    fun dueCount(now: Long): Int = cards.count { it.dueAtMillis <= now }
}

/**
 * Leitner spaced review: a card you knew moves up a box and comes back later; a card you missed
 * goes back to box 1 and comes back today.
 */
object Leitner {
    const val MAX_BOX = 5
    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** Days until a card in each box is due again (index = box). */
    private val INTERVAL_DAYS = longArrayOf(0, 0, 1, 3, 7, 16)

    fun review(card: DeckCard, knew: Boolean, now: Long): DeckCard {
        val box = if (knew) (card.box + 1).coerceAtMost(MAX_BOX) else 1
        return card.copy(box = box, dueAtMillis = now + INTERVAL_DAYS[box] * DAY_MS)
    }

    /** Indexes of cards due now, lowest box first, so the weakest cards come up first. */
    fun dueOrder(deck: StudyDeck, now: Long): List<Int> =
        deck.cards.indices.filter { deck.cards[it].dueAtMillis <= now }.sortedBy { deck.cards[it].box }
}
