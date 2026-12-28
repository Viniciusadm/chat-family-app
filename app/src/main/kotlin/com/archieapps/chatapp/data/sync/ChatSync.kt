package com.archieapps.chatapp.data.sync

import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.core.network.isRefusal
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.chats.ChatRepository
import com.archieapps.chatapp.data.keys.KeyExchange
import com.archieapps.chatapp.data.media.MediaDownloads
import com.archieapps.chatapp.data.messages.MessageRepository
import com.archieapps.chatapp.data.messages.OlderMessagesSource
import com.archieapps.chatapp.data.messages.RemoteMessage
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.remote.MessagePage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class ChatSync(
    private val api: Api,
    private val chats: ChatRepository,
    private val messages: MessageRepository,
    private val exchange: KeyExchange,
    private val downloads: MediaDownloads,
) : OlderMessagesSource {
    private class Pass {
        val lock = Mutex()
        val requested = AtomicLong()
        var finished = 0L
    }

    private val passes = ConcurrentHashMap<String, Pass>()
    private val slots = Semaphore(MAX_CHATS)
    private val complete: MutableSet<String> = ConcurrentHashMap.newKeySet()

    suspend fun sync(chatId: String) {
        val pass = passes.getOrPut(chatId, ::Pass)
        val ticket = pass.requested.incrementAndGet()
        pass.lock.withLock {
            if (pass.finished >= ticket) return
            slots.withPermit {
                val covered = pass.requested.get()
                pullChanges(chatId)
                pass.finished = covered
            }
        }
    }

    suspend fun syncAll(chatIds: Collection<String>) {
        val failures = coroutineScope {
            chatIds.map { async { failureOf { sync(it) } } }.awaitAll()
        }
        failures.firstNotNullOfOrNull { it }?.let { throw it }
    }

    override fun hasOlder(chatId: String): Boolean = chatId !in complete

    override suspend fun loadOlder(chatId: String, before: Long, count: Int): Int {
        if (messages.syncState(chatId).historySyncedAt != null) {
            complete.add(chatId)
            return 0
        }
        val rows = ignoringNetworkErrors {
            api.messages(chatId, MessagePage(before = Instant.ofEpochMilli(before).toString(), limit = count))
        } ?: return 0
        if (rows.size < count) complete.add(chatId)
        store(chatId, rows)
        return rows.size
    }

    fun reset() = complete.clear()

    private suspend fun pullChanges(chatId: String) {
        repairKey(chatId)
        try {
            pullPages(chatId)
        } catch (error: IOException) {
            if (!error.isRefusal) throw error
            chats.delete(chatId)
            return
        }
        repairKey(chatId)
    }

    private suspend fun repairKey(chatId: String) {
        failureOf { exchange.repair(chatId) }?.let { if (!it.isRefusal) throw it }
    }

    private suspend fun pullPages(chatId: String) {
        val state = messages.syncState(chatId)
        if (state.changedAt == null) {
            store(chatId, api.messages(chatId, MessagePage(before = FAR_FUTURE, limit = FIRST_PAGE)))
        }
        var cursor = state.changedAt ?: EPOCH
        var cursorId = state.changedMessageId
        var newest = state.newestMessageAt
        while (true) {
            val rows = api.messages(chatId, MessagePage(changedAfter = cursor, changedAfterId = cursorId, limit = PAGE_SIZE))
            store(chatId, rows, justReceived = state.historySyncedAt != null)
            val last = rows.lastOrNull { it.updatedAt != null }
            val stuck = last == null || (last.updatedAt == cursor && last.id == cursorId)
            val isLast = stuck || rows.size < PAGE_SIZE
            if (last != null) {
                newest = maxOf(newest ?: 0, rows.maxOf { parseTimestamp(it.createdAt) ?: 0 })
                cursor = checkNotNull(last.updatedAt)
                cursorId = last.id
            }
            if (rows.isNotEmpty() || state.historySyncedAt == null) {
                messages.saveSyncState(chatId, newest, cursor, cursorId, complete = isLast)
            }
            if (isLast) break
        }
        complete.add(chatId)
    }

    private suspend fun store(chatId: String, rows: List<RemoteMessage>, justReceived: Boolean = false) {
        messages.saveRemote(chatId, rows)
        val withMedia = rows.asReversed().filter { !it.isDeleted && (it.audioUrl ?: it.imageUrl) != null }
        downloads.enqueue(withMedia.map { it.id }, justReceived)
    }

    private companion object {
        const val MAX_CHATS = 3
        const val PAGE_SIZE = 100
        const val FIRST_PAGE = 50
        const val EPOCH = "1970-01-01T00:00:00Z"
        const val FAR_FUTURE = "9999-01-01T00:00:00Z"
    }
}

internal suspend fun failureOf(block: suspend () -> Unit): IOException? = try {
    block()
    null
} catch (error: IOException) {
    error
}
