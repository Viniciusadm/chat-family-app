package com.archieapps.chatapp.core.database

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList

enum class Table { SESSIONS, CHATS, MESSAGES, REACTIONS, MEMBERS, DEVICES }

data class Change(val table: Table, val chatId: String? = null)

class WriteTransaction(connection: SqlConnection) : SqlConnection by connection {
    internal val changes = LinkedHashSet<Change>()

    fun changed(table: Table, chatId: String? = null) {
        changes.add(Change(table, chatId))
    }
}

class AppDatabase(
    private val readDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(3),
    private val writeDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val open: () -> SqlConnection,
) {
    private class Subscriber(val accepts: (Change) -> Boolean) {
        val signal = Channel<Unit>(Channel.CONFLATED)
    }

    private val lock = Any()
    private val subscribers = CopyOnWriteArrayList<Subscriber>()

    @Volatile
    private var opened: SqlConnection? = null

    private fun connection(): SqlConnection = opened ?: synchronized(lock) {
        opened ?: open().also { opened = it }
    }

    suspend fun <T> read(block: SqlConnection.() -> T): T = withContext(readDispatcher) { connection().block() }

    suspend fun <T> write(block: WriteTransaction.() -> T): T = withContext(writeDispatcher) {
        val transaction = WriteTransaction(connection())
        val result = transaction.transaction { transaction.block() }
        publish(transaction.changes)
        result
    }

    fun changes(accepts: (Change) -> Boolean): Flow<Unit> = flow {
        val subscriber = Subscriber(accepts)
        subscribers.add(subscriber)
        try {
            emit(Unit)
            for (signal in subscriber.signal) emit(signal)
        } finally {
            subscribers.remove(subscriber)
        }
    }

    private fun publish(changes: Set<Change>) {
        if (changes.isEmpty()) return
        for (subscriber in subscribers) {
            if (changes.any(subscriber.accepts)) subscriber.signal.trySend(Unit)
        }
    }
}
