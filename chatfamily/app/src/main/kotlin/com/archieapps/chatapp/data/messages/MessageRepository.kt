package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.WriteTransaction
import com.archieapps.chatapp.core.database.exists
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.core.database.list
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingOp
import com.archieapps.chatapp.data.chats.clearedAt
import com.archieapps.chatapp.data.chats.findChat
import com.archieapps.chatapp.data.chats.refreshPreview
import com.archieapps.chatapp.data.chats.saveChat
import com.archieapps.chatapp.data.keys.KeyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

const val ENC_VERSION = 1

data class MessageSyncState(
    val historySyncedAt: Long? = null,
    val newestMessageAt: Long? = null,
    val changedAt: String? = null,
    val changedMessageId: String? = null,
)

class MessageRepository(
    private val database: AppDatabase,
    private val keys: KeyRepository,
    private val media: MediaStorage,
    private val now: () -> Long,
) {
    fun changes(chatId: String) = database.changes {
        it.table == Table.MESSAGES && (it.chatId == null || it.chatId == chatId)
    }

    fun allChanges() = database.changes { it.table == Table.MESSAGES }

    suspend fun message(id: String): Message? =
        database.read { first("$MESSAGE_SELECT WHERE m.id = ?", id, map = ::toMessage) }

    suspend fun latest(chatId: String, limit: Int): List<Message> = database.read {
        list(
            "$MESSAGE_SELECT WHERE m.chat_id = ? ORDER BY m.created_at DESC, m.id DESC LIMIT ?",
            chatId,
            limit,
            map = ::toMessage,
        )
    }

    suspend fun since(chatId: String, createdAt: Long): List<Message> = database.read {
        list(
            "$MESSAGE_SELECT WHERE m.chat_id = ? AND m.created_at >= ? ORDER BY m.created_at DESC, m.id DESC",
            chatId,
            createdAt,
            map = ::toMessage,
        )
    }

    suspend fun hasBefore(chatId: String, createdAt: Long): Boolean =
        database.read { exists("SELECT 1 FROM messages WHERE chat_id = ? AND created_at < ? LIMIT 1", chatId, createdAt) }

    suspend fun olderWindowStart(chatId: String, before: Long, count: Int): Long? = database.read {
        first(
            """
            SELECT MIN(created_at) AS start FROM (
                SELECT created_at FROM messages WHERE chat_id = ? AND created_at < ?
                ORDER BY created_at DESC LIMIT ?
            )
            """,
            chatId,
            before,
            count,
        ) { it.longOrNull("start") }
    }

    suspend fun images(chatId: String): List<Message> = database.read {
        list(
            """
            $MESSAGE_SELECT WHERE m.chat_id = ? AND m.type = 'image' AND m.is_deleted = 0
            ORDER BY m.created_at DESC, m.id DESC
            """,
            chatId,
            map = ::toMessage,
        )
    }

    suspend fun export(chatId: String, write: (Message) -> Unit) = database.read {
        forEach("$MESSAGE_SELECT WHERE m.chat_id = ? AND m.is_deleted = 0 ORDER BY m.created_at, m.id", chatId) {
            write(toMessage(it))
        }
    }

    suspend fun search(tenantId: String, memberId: String, query: String, chatId: String? = null): List<SearchResult> {
        val search = MessageSearch(query)
        if (search.isBlank) return emptyList()
        return database.read {
            forEach(
                """
                SELECT m.id, m.chat_id, m.sender_id, m.body, m.search_text, m.created_at
                FROM messages m INNER JOIN chats c ON c.id = m.chat_id
                WHERE c.tenant_id = ? AND instr(c.participants, ?) > 0 AND (? IS NULL OR m.chat_id = ?)
                    AND m.type = 'text' AND m.is_deleted = 0 AND m.body <> ''
                """,
                tenantId,
                Json.encodeToString(memberId),
                chatId,
                chatId,
            ) {
                search.offer(
                    SearchableMessage(
                        id = it.text("id"),
                        chatId = it.text("chat_id"),
                        senderId = it.text("sender_id"),
                        content = it.text("body"),
                        createdAt = it.long("created_at"),
                        normalizedContent = it.text("search_text"),
                    ),
                )
            }
            search.results()
        }
    }

    suspend fun unsent(type: MessageType): List<Message> = database.read {
        list(
            """
            $MESSAGE_SELECT WHERE m.status <> 'sent' AND m.type = ? AND m.is_deleted = 0
                AND (m.type <> 'audio' OR m.audio_path IS NOT NULL)
            ORDER BY m.created_at, m.id
            """,
            type.value,
            map = ::toMessage,
        )
    }

    suspend fun pendingOps(): List<Message> = database.read {
        list(
            "$MESSAGE_SELECT WHERE m.pending_op IS NOT NULL AND (m.status = 'sent' OR m.is_deleted = 1) ORDER BY m.updated_at, m.id",
            map = ::toMessage,
        )
    }

    suspend fun undecrypted(chatId: String): List<SealedText> = database.read {
        list("SELECT ciphertext, iv FROM messages WHERE chat_id = ? AND $UNDECRYPTED", chatId) {
            SealedText(it.text("ciphertext"), it.text("iv"))
        }
    }

    suspend fun sealed(id: String): SealedText? = database.read {
        findMessage(id)?.let { SealedText(it.ciphertext ?: return@let null, it.iv ?: return@let null) }
    }

    suspend fun missingMedia(chatId: String, limit: Int): List<Message> = database.read {
        list(
            """
            $MESSAGE_SELECT WHERE m.chat_id = ? AND m.is_deleted = 0 AND (
                (m.type = 'image' AND m.image_url IS NOT NULL AND m.image_path IS NULL)
                OR (m.type = 'audio' AND m.audio_url IS NOT NULL AND m.audio_path IS NULL)
            )
            ORDER BY m.created_at DESC, m.id DESC LIMIT ?
            """,
            chatId,
            limit,
            map = ::toMessage,
        )
    }

    suspend fun insertLocal(message: Message) = store(message.chatId, listOf(message.toRecord()))

    suspend fun saveRemote(chatId: String, messages: List<RemoteMessage>) {
        if (messages.isEmpty()) return
        val bodies = keys.decrypt(chatId, messages.map { it.sealedText() })
        store(chatId, messages.mapIndexedNotNull { index, message -> message.toRecord(chatId, bodies[index]) })
    }

    suspend fun decryptStored(chatId: String): Int {
        val stored = database.read {
            list("SELECT id, ciphertext, iv FROM messages WHERE chat_id = ? AND $UNDECRYPTED", chatId) {
                it.text("id") to SealedText(it.text("ciphertext"), it.text("iv"))
            }
        }
        val preview = database.read { findChat(chatId)?.preview }
        val sealedPreview = preview?.takeIf { it.text == null && it.type == MessageType.TEXT }?.let {
            if (it.ciphertext == null || it.iv == null) null else SealedText(it.ciphertext, it.iv)
        }
        val bodies = keys.decrypt(chatId, stored.map { it.second } + sealedPreview)
        val previewText = bodies.last()
        if (bodies.all { it == null }) return 0
        return write {
            var decrypted = 0
            stored.forEachIndexed { index, (id, sealed) ->
                val body = bodies[index] ?: return@forEachIndexed
                val current = findMessage(id) ?: return@forEachIndexed
                if (current.body != null || current.isDeleted || current.iv != sealed.iv) return@forEachIndexed
                updateMessage(current.copy(body = body))
                decrypted++
            }
            val chat = findChat(chatId)
            if (previewText != null && chat?.preview != null && chat.preview == preview) {
                saveChat(chat.copy(preview = chat.preview.copy(text = previewText)))
            }
            if (decrypted > 0) {
                refreshPreview(chatId, previewChanged = false)
                changed(Table.MESSAGES, chatId)
            }
            decrypted
        }
    }

    suspend fun updateStatus(id: String, status: MessageStatus) = mutate(id) { it.copy(status = status) }

    suspend fun updateUnsentStatus(id: String, status: MessageStatus) =
        mutate(id) { if (it.status == MessageStatus.SENT) it else it.copy(status = status) }

    suspend fun updateSealed(id: String, sealed: SealedText, encVersion: Int) =
        mutate(id) { it.copy(ciphertext = sealed.ciphertext, iv = sealed.iv, encVersion = encVersion) }

    suspend fun updateAudioPath(id: String, path: String?) = mutate(id) { it.copy(audioPath = path) }

    suspend fun updateImagePath(id: String, path: String?) = mutate(id) { it.copy(imagePath = path) }

    suspend fun saveMediaPaths(paths: Map<String, String>) {
        val orphans = ArrayList<String>()
        applyChanges {
            orphans.clear()
            paths.mapNotNull { (id, path) ->
                val record = findMessage(id)
                if (record == null || record.isDeleted || record.type == MessageType.TEXT) {
                    orphans.add(path)
                    return@mapNotNull null
                }
                val updated = if (record.type == MessageType.AUDIO) record.copy(audioPath = path) else record.copy(imagePath = path)
                Update(record, updated)
            }
        }
        if (orphans.isNotEmpty()) withContext(Dispatchers.IO) { media.deleteFiles(orphans) }
    }

    suspend fun confirmSent(id: String, sealed: SealedText, sentBody: String?) = mutate(id) {
        if (it.status == MessageStatus.SENT) return@mutate it
        it.copy(
            status = MessageStatus.SENT,
            ciphertext = sealed.ciphertext,
            iv = sealed.iv,
            encVersion = ENC_VERSION,
        ).withEditMadeWhileSending(sentBody)
    }

    suspend fun confirmUpload(id: String, url: String) = mutate(id) {
        val sent = it.copy(status = MessageStatus.SENT)
        if (it.type == MessageType.AUDIO) {
            sent.copy(audioUrl = url)
        } else {
            sent.copy(imageUrl = url, imageSource = it.imageSource.takeIf { _ -> it.imagePath == null })
        }
    }

    suspend fun confirmEdit(id: String, sealed: SealedText, sentBody: String) = mutate(id) {
        if (it.pendingOp != PendingOp.UPDATE) return@mutate it
        val sent = it.copy(ciphertext = sealed.ciphertext, iv = sealed.iv, encVersion = ENC_VERSION, opAttempts = 0)
        if (it.body != sentBody) sent.copy(originalBody = sentBody) else sent.copy(pendingOp = null, originalBody = null, updatedAt = now())
    }

    suspend fun edit(id: String, body: String) = mutate(id) {
        if (it.isDeleted) return@mutate it
        if (it.status != MessageStatus.SENT) return@mutate it.copy(body = body, updatedAt = now())
        val editedAt = now()
        it.copy(
            body = body,
            originalBody = it.originalBody ?: it.body,
            isEdited = true,
            editedAt = editedAt,
            pendingOp = PendingOp.UPDATE,
            opAttempts = 0,
            updatedAt = editedAt,
        )
    }

    suspend fun delete(id: String) = mutate(id) {
        if (it.isDeleted) return@mutate it
        val deletedAt = now()
        it.copy(
            isDeleted = true,
            deletedAt = deletedAt,
            pendingOp = PendingOp.DELETE,
            opAttempts = 0,
            updatedAt = deletedAt,
        )
    }

    suspend fun cancelUnsent(id: String) = mutate(id) {
        it.copy(status = MessageStatus.SENT, pendingOp = null, updatedAt = now()).settled()
    }

    suspend fun confirmOp(id: String, op: PendingOp) = mutate(id) {
        if (it.pendingOp != op) it else it.copy(pendingOp = null, opAttempts = 0, updatedAt = now()).settled()
    }

    suspend fun countOpAttempt(id: String): Int = database.write {
        execute("UPDATE messages SET op_attempts = op_attempts + 1 WHERE id = ?", id)
        first("SELECT op_attempts FROM messages WHERE id = ?", id) { it.int("op_attempts") } ?: 0
    }

    suspend fun abandonOp(id: String) {
        val record = database.read { findMessage(id) } ?: return
        val serverBody = if (record.pendingOp == PendingOp.UPDATE && record.ciphertext != null && record.iv != null) {
            keys.decrypt(record.chatId, listOf(SealedText(record.ciphertext, record.iv))).single()
        } else {
            null
        }
        mutate(id) {
            val reverted = it.copy(pendingOp = null, opAttempts = 0, updatedAt = now())
            when {
                it.pendingOp != record.pendingOp || it.updatedAt != record.updatedAt -> it
                it.pendingOp == PendingOp.DELETE -> reverted.copy(isDeleted = false, deletedAt = null)
                it.pendingOp == PendingOp.UPDATE -> {
                    val body = serverBody ?: it.originalBody ?: it.body
                    val neverEdited = it.originalBody != null && body == it.originalBody
                    reverted.copy(
                        body = body,
                        originalBody = null,
                        isEdited = it.isEdited && !neverEdited,
                        editedAt = it.editedAt.takeUnless { neverEdited },
                    )
                }
                else -> it
            }
        }
    }

    suspend fun clearedAt(chatId: String): Long? = database.read { clearedAt(chatId) }

    suspend fun clearChat(chatId: String) {
        val clearedAt = now()
        withContext(NonCancellable) {
            write {
                execute("INSERT OR IGNORE INTO chat_sync (chat_id) VALUES (?)", chatId)
                execute("UPDATE chat_sync SET cleared_at = ? WHERE chat_id = ?", clearedAt, chatId)
                execute(
                    """
                    DELETE FROM message_reactions WHERE message_id IN (
                        SELECT id FROM messages WHERE chat_id = ? AND created_at <= ?
                    )
                    """,
                    chatId,
                    clearedAt,
                )
                execute("DELETE FROM messages WHERE chat_id = ? AND created_at <= ?", chatId, clearedAt)
                refreshPreview(chatId, previewChanged = true)
                changed(Table.MESSAGES, chatId)
                changed(Table.REACTIONS, chatId)
            }
            withContext(Dispatchers.IO) { media.deleteChat(chatId) }
            write { changed(Table.MESSAGES, chatId) }
        }
    }

    suspend fun syncState(chatId: String): MessageSyncState = database.read {
        first("SELECT * FROM chat_sync WHERE chat_id = ?", chatId, map = ::toSyncState)
    } ?: MessageSyncState()

    suspend fun syncStates(): Map<String, MessageSyncState> = database.read {
        list("SELECT * FROM chat_sync") { it.text("chat_id") to toSyncState(it) }.toMap()
    }

    suspend fun saveSyncState(
        chatId: String,
        newestMessageAt: Long?,
        changedAt: String? = null,
        changedMessageId: String? = null,
        complete: Boolean = true,
    ) = database.write {
        execute("INSERT OR IGNORE INTO chat_sync (chat_id) VALUES (?)", chatId)
        execute(
            """
            UPDATE chat_sync SET history_synced_at = COALESCE(?, history_synced_at),
                newest_message_at = COALESCE(?, newest_message_at)
            WHERE chat_id = ?
            """,
            if (complete) now() else null,
            newestMessageAt,
            chatId,
        )
        if (changedAt != null) {
            execute(
                "UPDATE chat_sync SET changed_at = ?, changed_message_id = ? WHERE chat_id = ?",
                changedAt,
                changedMessageId,
                chatId,
            )
        }
    }

    private suspend fun store(chatId: String, records: List<MessageRecord>) = applyChanges {
        val clearedAt = clearedAt(chatId)
        records.filter { clearedAt == null || it.createdAt > clearedAt }.map { record ->
            val existing = findMessage(record.id)
            Update(existing, mergeMessage(existing, record))
        }
    }

    private suspend fun mutate(id: String, transform: (MessageRecord) -> MessageRecord) = applyChanges {
        val existing = findMessage(id)
        if (existing == null) emptyList() else listOf(Update(existing, transform(existing)))
    }

    private class Update(val before: MessageRecord?, val after: MessageRecord)

    private suspend fun applyChanges(plan: WriteTransaction.() -> List<Update>) = withContext(NonCancellable) {
        val orphanFiles = write {
            val updates = plan().filter { it.before != it.after }.associateBy { it.after.id }.values
            val chats = updates.groupBy { it.after.chatId }
            val previewChanged = chats.filterKeys { chatId ->
                val preview = findChat(chatId)?.preview
                chats.getValue(chatId).any { (it.before != null) && preview?.isMessage(it.before.createdAt, it.before.iv) == true }
            }.keys
            for (update in updates) {
                if (update.before == null) insertMessage(update.after) else updateMessage(update.after)
                if (update.after.isDeleted && update.after.pendingOp == null) {
                    execute(
                        "UPDATE messages SET reply_preview = NULL WHERE reply_id = ? AND reply_preview IS NOT NULL",
                        update.after.id,
                    )
                }
            }
            for (chatId in chats.keys) {
                refreshPreview(chatId, chatId in previewChanged)
                changed(Table.MESSAGES, chatId)
            }
            updates.flatMap { it.before?.localFiles.orEmpty() - it.after.localFiles.toSet() }
        }
        if (orphanFiles.isNotEmpty()) withContext(Dispatchers.IO) { media.deleteFiles(orphanFiles) }
    }

    private suspend fun <T> write(block: WriteTransaction.() -> T): T = database.write(block)

    private fun MessageRecord.settled(): MessageRecord =
        if (isDeleted) withoutContent() else copy(originalBody = null)

    private fun toSyncState(row: SqlRow) = MessageSyncState(
        historySyncedAt = row.longOrNull("history_synced_at"),
        newestMessageAt = row.longOrNull("newest_message_at"),
        changedAt = row.textOrNull("changed_at"),
        changedMessageId = row.textOrNull("changed_message_id"),
    )

    private companion object {
        const val UNDECRYPTED = "type = 'text' AND body IS NULL AND ciphertext IS NOT NULL AND iv IS NOT NULL AND is_deleted = 0"
    }
}
