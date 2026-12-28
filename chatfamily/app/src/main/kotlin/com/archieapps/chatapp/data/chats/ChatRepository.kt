package com.archieapps.chatapp.data.chats

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.WriteTransaction
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.core.database.list
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.keys.KeyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class ChatRepository(
    private val database: AppDatabase,
    private val keys: KeyRepository,
    private val media: MediaStorage,
) {
    fun changes() = database.changes { it.table == Table.CHATS }

    suspend fun chats(tenantId: String): List<Chat> = database.read {
        list(
            """
            SELECT * FROM chats WHERE tenant_id = ?
            ORDER BY COALESCE(last_message_at, updated_at, 0) DESC, name, id
            """,
            tenantId,
        ) { toChatRecord(it).toChat() }
    }

    suspend fun chat(chatId: String): Chat? = database.read { findChat(chatId)?.toChat() }

    suspend fun saveRemote(chat: RemoteChat, memberId: String) {
        val record = decryptPreviews(listOf(chat), memberId).single()
        database.write { merge(record, memberId) }
    }

    suspend fun replaceRemote(tenantId: String, chats: List<RemoteChat>, memberId: String) {
        val records = decryptPreviews(chats, memberId)
        val kept = records.mapTo(HashSet()) { it.id }
        withContext(NonCancellable) {
            val removed = database.write {
                records.forEach { merge(it, memberId) }
                val stale = list("SELECT id FROM chats WHERE tenant_id = ?", tenantId) { it.text("id") }.filter { it !in kept }
                stale.forEach { deleteRows(it) }
                stale
            }
            cleanUp(removed)
        }
    }

    suspend fun delete(chatId: String) = withContext(NonCancellable) {
        database.write { deleteRows(chatId) }
        cleanUp(listOf(chatId))
    }

    suspend fun readLocally(chatId: String, memberId: String, readAt: Long) = database.write {
        val chat = findChat(chatId) ?: return@write
        if ((chat.readUpTo[memberId] ?: 0) >= readAt && chat.unreadCount == 0) return@write
        applyRead(chatId, memberId, readAt, memberId)
        execute("INSERT OR IGNORE INTO chat_sync (chat_id) VALUES (?)", chatId)
        execute(
            "UPDATE chat_sync SET pending_read_at = MAX(COALESCE(pending_read_at, 0), ?) WHERE chat_id = ?",
            readAt,
            chatId,
        )
    }

    suspend fun pendingReads(): Map<String, Long> = database.read {
        list("SELECT chat_id, pending_read_at FROM chat_sync WHERE pending_read_at IS NOT NULL") {
            it.text("chat_id") to it.long("pending_read_at")
        }.toMap()
    }

    suspend fun confirmRead(chatId: String, readAt: Long) = database.write {
        execute("UPDATE chat_sync SET pending_read_at = NULL WHERE chat_id = ? AND pending_read_at = ?", chatId, readAt)
    }

    suspend fun markRead(chatId: String, memberId: String, readAt: Long, currentMemberId: String) =
        database.write { applyRead(chatId, memberId, readAt, currentMemberId) }

    private fun WriteTransaction.applyRead(chatId: String, memberId: String, readAt: Long, currentMemberId: String) {
        val chat = findChat(chatId) ?: return
        val previous = chat.readUpTo[memberId] ?: 0
        val isCurrent = memberId == currentMemberId
        if (previous >= readAt && (!isCurrent || chat.unreadCount == 0)) return
        val target = maxOf(readAt, previous)
        val unread = if (isCurrent) countUnread(chatId, memberId, target) else chat.unreadCount
        val updated = chat.copy(readUpTo = chat.readUpTo + (memberId to target), unreadCount = unread)
        if (updated != chat) saveChat(updated)
    }

    private suspend fun decryptPreviews(chats: List<RemoteChat>, memberId: String): List<ChatRecord> =
        chats.map { chat -> chat.toRecord(memberId, keys.decrypt(chat.id, listOf(chat.sealedPreview())).single()) }

    private fun WriteTransaction.countUnread(chatId: String, memberId: String, readAt: Long): Int = first(
        """
        SELECT COUNT(*) AS total FROM messages
        WHERE chat_id = ? AND created_at > ? AND sender_id <> ? AND status = 'sent' AND is_deleted = 0
        """,
        chatId,
        readAt,
        memberId,
    ) { it.int("total") } ?: 0

    private fun WriteTransaction.merge(incoming: ChatRecord, memberId: String) {
        val existing = findChat(incoming.id)
        val readHere = existing?.readUpTo?.get(memberId) ?: 0
        val readAhead = readHere > (incoming.readUpTo[memberId] ?: 0)
        val received = if (readAhead) incoming.copy(unreadCount = countUnread(incoming.id, memberId, readHere)) else incoming
        val merged = mergeChat(existing, received, clearedAt(incoming.id))
        if (merged != existing) saveChat(merged)
    }

    private fun WriteTransaction.deleteRows(chatId: String) {
        execute("DELETE FROM chats WHERE id = ?", chatId)
        for (table in listOf("messages", "message_reactions", "chat_sync", "key_share_recipients")) {
            execute("DELETE FROM $table WHERE chat_id = ?", chatId)
        }
        changed(Table.CHATS, chatId)
        changed(Table.MESSAGES, chatId)
        changed(Table.REACTIONS, chatId)
    }

    private suspend fun cleanUp(chatIds: List<String>) {
        try {
            keys.removeConversationKeys(chatIds)
        } finally {
            withContext(Dispatchers.IO) { chatIds.forEach(media::deleteChat) }
        }
    }
}
