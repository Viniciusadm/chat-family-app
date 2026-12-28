package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.data.Message
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex

interface OlderMessagesSource {
    fun hasOlder(chatId: String): Boolean
    suspend fun loadOlder(chatId: String, before: Long, count: Int): Int
}

data class MessageWindowState(val messages: List<Message>, val hasOlder: Boolean)

class MessageWindow(
    private val chatId: String,
    private val messages: MessageRepository,
    private val remote: OlderMessagesSource,
) {
    private val reloads = MutableStateFlow(0)
    private val loadingLock = Mutex()

    @Volatile
    private var start: Long? = null

    @Volatile
    private var oldest: Long? = null

    val state: Flow<MessageWindowState> = combine(messages.changes(chatId), reloads) { _, _ -> }
        .conflate()
        .map { read() }
        .distinctUntilChanged()

    suspend fun loadOlder() {
        val before = oldest ?: return
        if (!loadingLock.tryLock()) return
        try {
            var next = messages.olderWindowStart(chatId, before, PAGE_SIZE)
            if (next == null && messages.clearedAt(chatId) == null && remote.hasOlder(chatId) &&
                remote.loadOlder(chatId, before, PAGE_SIZE) > 0
            ) {
                next = messages.olderWindowStart(chatId, before, PAGE_SIZE)
            }
            if (next != null) start = next
            reloads.update { it + 1 }
        } finally {
            loadingLock.unlock()
        }
    }

    suspend fun reveal(messageId: String): Boolean {
        val message = messages.message(messageId)?.takeIf { it.chatId == chatId } ?: return false
        val loadedFrom = start ?: oldest
        if (loadedFrom != null && message.createdAt >= loadedFrom) return true
        start = messages.olderWindowStart(chatId, message.createdAt, REVEAL_CONTEXT) ?: message.createdAt
        reloads.update { it + 1 }
        return true
    }

    private suspend fun read(): MessageWindowState {
        val from = start
        val loaded = if (from != null) messages.since(chatId, from) else messages.latest(chatId, PAGE_SIZE)
        val first = loaded.lastOrNull()?.createdAt
        oldest = first
        if (from == null && start == null && loaded.size >= PAGE_SIZE) start = first
        return MessageWindowState(
            messages = loaded,
            hasOlder = first != null && (messages.hasBefore(chatId, first) || remote.hasOlder(chatId)),
        )
    }

    companion object {
        const val PAGE_SIZE = 50
        private const val REVEAL_CONTEXT = 10
    }
}
