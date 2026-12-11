package ai.intentkey.core.assistant

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatHistoryTest {
    private fun chat(id: String, at: Long, vararg texts: String) =
        Conversation(id, id, at, texts.mapIndexed { i, t -> SavedMessage(if (i % 2 == 0) "user" else "assistant", t) })

    @Test
    fun `newest conversation first, replacing by id and dropping empty ones`() {
        var list = ChatHistory.upsert(emptyList(), chat("a", 1, "hi", "hello"))
        list = ChatHistory.upsert(list, chat("b", 2, "plan my day"))
        list = ChatHistory.upsert(list, chat("a", 3, "hi", "hello", "more"))
        assertEquals(listOf("a", "b"), list.map { it.id })
        assertEquals(3, list.first().messages.size)
        assertEquals(listOf("b"), ChatHistory.upsert(list, chat("a", 4)).map { it.id })
    }

    @Test
    fun `keeps at most the configured number of conversations and messages`() {
        var list = emptyList<Conversation>()
        for (i in 1..40) list = ChatHistory.upsert(list, chat("c$i", i.toLong(), "q"))
        assertEquals(ChatHistory.MAX_CONVERSATIONS, list.size)
        assertEquals("c40", list.first().id)
        val long = chat("long", 99, *Array(150) { "m$it" })
        assertEquals(ChatHistory.MAX_MESSAGES, ChatHistory.upsert(emptyList(), long).single().messages.size)
    }

    @Test
    fun `titles come from the first question on one line`() {
        assertEquals("Plan my day", ChatHistory.titleFor(listOf(SavedMessage("user", "Plan\n my   day")), "New chat"))
        assertEquals("New chat", ChatHistory.titleFor(emptyList(), "New chat"))
        assertEquals(48, ChatHistory.titleFor(listOf(SavedMessage("user", "x".repeat(100))), "").length)
    }
}
