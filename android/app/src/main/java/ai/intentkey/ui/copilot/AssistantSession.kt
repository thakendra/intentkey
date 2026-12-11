package ai.intentkey.ui.copilot

import ai.intentkey.AppGraph
import ai.intentkey.core.action.AskMode
import ai.intentkey.core.action.AskRequest
import ai.intentkey.core.action.ChatMessage
import ai.intentkey.core.action.PlannedTask
import ai.intentkey.core.assistant.ChatHistory
import ai.intentkey.core.assistant.Conversation
import ai.intentkey.core.assistant.SavedMessage
import ai.intentkey.core.planner.Planner
import ai.intentkey.net.ActionError
import ai.intentkey.net.AssistOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * The assistant conversation. Each turn sends the conversation so far plus the titles and times of
 * nearby planner tasks. Conversations are saved in [file] on this phone (unless the user turns chat
 * history off) and never backed up.
 */
class AssistantSession(private val graph: AppGraph, private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    data class Entry(
        val role: String,
        val text: String,
        val tasks: List<PlannedTask> = emptyList(),
        val added: Set<Int> = emptySet(),
        val error: ActionError? = null,
        /** 👍 (true) or 👎 (false), once the user rates an answer. */
        val helpful: Boolean? = null,
    )

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _pending = MutableStateFlow<String?>(null)
    /** A prompt from elsewhere (Home, a task, a note, the keyboard) to send when the assistant opens. */
    val pending: StateFlow<String?> = _pending
    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    /** Saved conversations, newest first. */
    val conversations: StateFlow<List<Conversation>> = _conversations
    private val _currentId = MutableStateFlow(UUID.randomUUID().toString())
    val currentId: StateFlow<String> = _currentId

    private val loaded = CompletableDeferred<Unit>()
    private val fileLock = Mutex()
    private val serializer = ListSerializer(Conversation.serializer())

    init {
        graph.scope.launch {
            _conversations.value = withContext(Dispatchers.IO) {
                runCatching { graph.json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())
            }
            loaded.complete(Unit)
        }
    }

    fun queue(prompt: String) {
        _pending.value = prompt
    }

    fun takePending(): String? = _pending.value.also { _pending.value = null }

    /** Starts a new conversation with [prompt]: questions from a task, a note or the keyboard stand on their own. */
    suspend fun startWith(prompt: String, mode: AskMode = AskMode.CHAT) {
        if (_loading.value) return
        if (_entries.value.isNotEmpty()) newChat()
        send(prompt, mode)
    }

    suspend fun send(text: String, mode: AskMode) {
        val clean = text.trim()
        if (clean.isEmpty() || _loading.value) return
        _entries.update { it + Entry(ChatMessage.USER, clean) }
        _loading.value = true
        val history = _entries.value.filter { it.error == null }.takeLast(MAX_TURNS).map { ChatMessage(it.role, it.text.take(4000)) }
        val today = LocalDate.now()
        val request = AskRequest(
            messages = history.dropWhile { it.role != ChatMessage.USER },
            mode = mode,
            today = today.toString(),
            schedule = Planner.schedule(graph.privateData.current.tasks, today),
        )
        val id = _currentId.value
        val reply = when (val outcome = graph.transforms.ask(request)) {
            is AssistOutcome.Success -> Entry(ChatMessage.ASSISTANT, outcome.value.answer, outcome.value.tasks)
            is AssistOutcome.Failure -> Entry(ChatMessage.ASSISTANT, "", error = outcome.error)
        }
        // The user may have opened another conversation while waiting; the answer belongs to this one.
        if (_currentId.value == id) _entries.update { it + reply }
        _loading.value = false
        save()
    }

    suspend fun addTask(entryIndex: Int, taskIndex: Int) {
        val entry = _entries.value.getOrNull(entryIndex) ?: return
        val task = entry.tasks.getOrNull(taskIndex) ?: return
        if (taskIndex in entry.added) return
        graph.taskService.addPlanned(listOf(task))
        _entries.update { list -> list.mapIndexed { i, e -> if (i == entryIndex) e.copy(added = e.added + taskIndex) else e } }
        save()
    }

    /** 👍/👎 on an answer: kept with the chat; only the vote (no text) goes to IntentKey. */
    suspend fun rate(entryIndex: Int, helpful: Boolean): Boolean {
        val entry = _entries.value.getOrNull(entryIndex) ?: return false
        if (entry.role != ChatMessage.ASSISTANT || entry.helpful == helpful) return false
        _entries.update { list -> list.mapIndexed { i, e -> if (i == entryIndex) e.copy(helpful = helpful) else e } }
        save()
        return graph.transforms.rateAi("ask", helpful)
    }

    /** Retries the last message after an error. */
    suspend fun retry(mode: AskMode) {
        val list = _entries.value
        val lastUser = list.indexOfLast { it.role == ChatMessage.USER }
        if (lastUser < 0) return
        _entries.value = list.take(lastUser)
        send(list[lastUser].text, mode)
    }

    /** The current conversation is already saved; this just starts a fresh one. */
    fun newChat() {
        _entries.value = emptyList()
        _currentId.value = UUID.randomUUID().toString()
    }

    fun open(id: String) {
        val conversation = _conversations.value.firstOrNull { it.id == id } ?: return
        _currentId.value = id
        _entries.value = conversation.messages.map { Entry(it.role, it.text, it.tasks, it.added, helpful = it.helpful) }
    }

    suspend fun delete(id: String) {
        loaded.await()
        _conversations.update { list -> list.filter { it.id != id } }
        write()
        if (id == _currentId.value) newChat()
    }

    /** Deletes every saved conversation (turning history off, or deleting data on this phone). */
    suspend fun deleteSaved(clearCurrent: Boolean) {
        loaded.await()
        _conversations.value = emptyList()
        fileLock.withLock { withContext(Dispatchers.IO) { file.delete() } }
        if (clearCurrent) newChat()
    }

    private suspend fun save() {
        if (!graph.privateData.current.keepChatHistory) return
        loaded.await()
        val messages = _entries.value.filter { it.error == null }.map { SavedMessage(it.role, it.text, it.tasks, it.added, it.helpful) }
        val conversation = Conversation(_currentId.value, ChatHistory.titleFor(messages, "…"), clock(), messages)
        _conversations.update { ChatHistory.upsert(it, conversation) }
        write()
    }

    private suspend fun write() = fileLock.withLock {
        val text = graph.json.encodeToString(serializer, _conversations.value)
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }

    private companion object {
        const val MAX_TURNS = 20
    }
}
