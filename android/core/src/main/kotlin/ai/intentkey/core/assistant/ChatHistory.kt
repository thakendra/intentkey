package ai.intentkey.core.assistant

import ai.intentkey.core.action.PlannedTask
import kotlinx.serialization.Serializable

@Serializable
data class SavedMessage(
    val role: String,
    val text: String,
    val tasks: List<PlannedTask> = emptyList(),
    /** Indexes of [tasks] already added to the planner. */
    val added: Set<Int> = emptySet(),
    /** The user's 👍 (true) or 👎 (false) on an answer. */
    val helpful: Boolean? = null,
)

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val updatedAtMillis: Long,
    val messages: List<SavedMessage>,
)

/** Assistant conversations saved on this phone: newest first, bounded in count and length. */
object ChatHistory {
    const val MAX_CONVERSATIONS = 30
    const val MAX_MESSAGES = 100
    private const val MAX_MESSAGE_CHARS = 8000

    /** Adds or replaces [conversation] at the top; empty conversations are dropped. */
    fun upsert(list: List<Conversation>, conversation: Conversation): List<Conversation> {
        val others = list.filter { it.id != conversation.id }
        if (conversation.messages.isEmpty()) return others
        val trimmed = conversation.copy(messages = conversation.messages.takeLast(MAX_MESSAGES).map { it.copy(text = it.text.take(MAX_MESSAGE_CHARS)) })
        return (listOf(trimmed) + others).sortedByDescending { it.updatedAtMillis }.take(MAX_CONVERSATIONS)
    }

    /** The first question, on one line, as the conversation's name. */
    fun titleFor(messages: List<SavedMessage>, fallback: String): String {
        val first = messages.firstOrNull { it.role == "user" }?.text?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        return when {
            first.isEmpty() -> fallback
            first.length <= 48 -> first
            else -> first.take(47).trimEnd() + "…"
        }
    }
}
