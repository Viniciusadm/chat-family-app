package com.archieapps.chatapp.data.chats

import com.archieapps.chatapp.core.database.SqlConnection
import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.WriteTransaction
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.ChatPreview
import com.archieapps.chatapp.data.MessageType
import kotlinx.serialization.json.Json

internal data class PreviewRecord(
    val text: String?,
    val type: MessageType,
    val sentAt: Long,
    val ciphertext: String?,
    val iv: String?,
) {
    fun isMessage(createdAt: Long, messageIv: String?): Boolean = createdAt >= sentAt || (iv != null && iv == messageIv)
}

internal data class ChatRecord(
    val id: String,
    val tenantId: String,
    val participants: List<String>,
    val isGroup: Boolean,
    val name: String,
    val photoUrl: String?,
    val photoPath: String?,
    val unreadCount: Int,
    val readUpTo: Map<String, Long>,
    val preview: PreviewRecord?,
    val updatedAt: Long?,
) {
    fun toChat() = Chat(
        id = id,
        tenantId = tenantId,
        participants = participants,
        isGroup = isGroup,
        name = name,
        photoUrl = photoUrl,
        photoPath = photoPath,
        unreadCount = unreadCount,
        readUpTo = readUpTo,
        lastMessage = preview?.let { ChatPreview(it.text, it.type, it.sentAt) },
    )
}

internal fun toChatRecord(row: SqlRow) = ChatRecord(
    id = row.text("id"),
    tenantId = row.text("tenant_id"),
    participants = Json.decodeFromString(row.text("participants")),
    isGroup = row.flag("is_group"),
    name = row.text("name"),
    photoUrl = row.textOrNull("photo_url"),
    photoPath = row.textOrNull("photo_path"),
    unreadCount = row.int("unread_count"),
    readUpTo = Json.decodeFromString(row.text("read_up_to")),
    preview = row.longOrNull("last_message_at")?.let {
        PreviewRecord(
            text = row.textOrNull("last_message_text"),
            type = MessageType.from(row.textOrNull("last_message_type")),
            sentAt = it,
            ciphertext = row.textOrNull("last_message_ciphertext"),
            iv = row.textOrNull("last_message_iv"),
        )
    },
    updatedAt = row.longOrNull("updated_at"),
)

internal fun mergeChat(existing: ChatRecord?, incoming: ChatRecord, clearedAt: Long?): ChatRecord {
    val visible = incoming.preview?.takeIf { clearedAt == null || it.sentAt > clearedAt }
    if (existing == null) return incoming.copy(preview = visible)
    return incoming.copy(
        preview = mergePreview(existing.preview, visible),
        readUpTo = (existing.readUpTo.keys + incoming.readUpTo.keys).associateWith {
            maxOf(existing.readUpTo[it] ?: 0, incoming.readUpTo[it] ?: 0)
        },
        updatedAt = incoming.updatedAt ?: existing.updatedAt,
    )
}

private fun mergePreview(existing: PreviewRecord?, incoming: PreviewRecord?): PreviewRecord? = when {
    existing == null || incoming == null -> incoming ?: existing
    incoming.iv != null && incoming.iv == existing.iv -> existing.copy(text = existing.text ?: incoming.text)
    incoming.sentAt >= existing.sentAt && incoming.iv != null -> incoming
    incoming.sentAt > existing.sentAt -> incoming
    else -> existing
}

internal fun SqlConnection.findChat(chatId: String): ChatRecord? =
    first("SELECT * FROM chats WHERE id = ?", chatId, map = ::toChatRecord)

internal fun SqlConnection.clearedAt(chatId: String): Long? =
    first("SELECT cleared_at FROM chat_sync WHERE chat_id = ? AND cleared_at IS NOT NULL", chatId) { it.long("cleared_at") }

internal fun WriteTransaction.saveChat(chat: ChatRecord) {
    execute(
        """
        INSERT OR REPLACE INTO chats (
            id, tenant_id, participants, is_group, name, photo_url, photo_path, unread_count, read_up_to,
            last_message_text, last_message_type, last_message_at, last_message_ciphertext, last_message_iv, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        chat.id,
        chat.tenantId,
        Json.encodeToString(chat.participants),
        chat.isGroup,
        chat.name,
        chat.photoUrl,
        chat.photoPath,
        chat.unreadCount,
        Json.encodeToString(chat.readUpTo),
        chat.preview?.text,
        chat.preview?.type?.value,
        chat.preview?.sentAt,
        chat.preview?.ciphertext,
        chat.preview?.iv,
        chat.updatedAt,
    )
    changed(Table.CHATS, chat.id)
}

internal fun WriteTransaction.refreshPreview(chatId: String, previewChanged: Boolean) {
    val chat = findChat(chatId) ?: return
    val newest = first(
        """
        SELECT type, body, created_at, ciphertext, iv FROM messages
        WHERE chat_id = ? AND is_deleted = 0 ORDER BY created_at DESC, id DESC LIMIT 1
        """,
        chatId,
    ) {
        PreviewRecord(
            text = it.textOrNull("body"),
            type = MessageType.from(it.text("type")),
            sentAt = it.long("created_at"),
            ciphertext = it.textOrNull("ciphertext"),
            iv = it.textOrNull("iv"),
        )
    }
    val current = chat.preview
    val replaces = previewChanged || current == null ||
        (newest != null && current.isMessage(newest.sentAt, newest.iv))
    if (replaces && newest != current) saveChat(chat.copy(preview = newest))
}
