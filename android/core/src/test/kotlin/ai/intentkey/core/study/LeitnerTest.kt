package ai.intentkey.core.study

import kotlin.test.Test
import kotlin.test.assertEquals

class LeitnerTest {
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun knownCardsMoveUpAndComeBackLater() {
        var card = DeckCard("Cell", "Unit of life")
        card = Leitner.review(card, knew = true, now = 0)
        assertEquals(2, card.box)
        assertEquals(day, card.dueAtMillis)
        card = Leitner.review(card, knew = true, now = day)
        assertEquals(3, card.box)
        assertEquals(day + 3 * day, card.dueAtMillis)
        repeat(5) { card = Leitner.review(card, knew = true, now = 0) }
        assertEquals(Leitner.MAX_BOX, card.box)
    }

    @Test
    fun missedCardsGoBackToBoxOneToday() {
        val card = Leitner.review(DeckCard("a", "b", box = 4, dueAtMillis = 0), knew = false, now = 500)
        assertEquals(1, card.box)
        assertEquals(500, card.dueAtMillis)
    }

    @Test
    fun weakestDueCardsComeFirst() {
        val deck = StudyDeck(
            "d", "Deck", 0,
            listOf(DeckCard("a", "", box = 3), DeckCard("b", "", box = 1), DeckCard("c", "", box = 2, dueAtMillis = 10 * day)),
        )
        assertEquals(listOf(1, 0), Leitner.dueOrder(deck, now = day))
        assertEquals(2, deck.dueCount(day))
    }
}
