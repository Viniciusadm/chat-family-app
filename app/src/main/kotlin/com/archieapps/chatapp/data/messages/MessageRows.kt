package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.data.AudioAttachment
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingOp
import com.archieapps.chatapp.data.ReplySnapshot

internal const val MESSAGE_SELECT = """
    SELECT m.id, m.chat_id, m.sender_id, m.type, m.status, m.created_at, m.body,
        m.audio_url, m.audio_path, m.audio_duration,
        m.image_url, m.image_path, m.image_source, m.image_width, m.image_height, m.image_size,
        m.reply_id, m.reply_sender_id, m.reply_sender_name, m.reply_type, m.reply_preview,
        m.is_edited, m.edited_at, m.is_deleted, m.deleted_at, m.pending_op,
        quoted.body AS quoted_body, quoted.is_deleted AS quoted_is_deleted
    FROM messages m LEFT JOIN messages quoted ON quoted.id = m.reply_id
"""

internal fun toMessage(row: SqlRow): Message {
    val type = MessageType.from(row.text("type"))
    val status = MessageStatus.from(row.text("status"))
    val body = row.textOrNull("body")
    val isDeleted = row.flag("is_deleted")
    return Message(
        id = row.text("id"),
        chatId = row.text("chat_id"),
        senderId = row.text("sender_id"),
        type = type,
        createdAt = row.long("created_at"),
        content = body.orEmpty(),
        status = status,
        audio = if (type == MessageType.AUDIO) {
            AudioAttachment(row.textOrNull("audio_url"), row.textOrNull("audio_path"), row.doubleOrNull("audio_duration"))
        } else {
            null
        },
        image = if (type == MessageType.IMAGE) toImage(row) else null,
        replyTo = row.textOrNull("reply_id")?.let { toReply(it, row) },
        decryptionFailed = type == MessageType.TEXT && status == MessageStatus.SENT && body == null && !isDeleted,
        isEdited = row.flag("is_edited"),
        editedAt = row.longOrNull("edited_at"),
        isDeleted = isDeleted,
        deletedAt = row.longOrNull("deleted_at"),
        pendingOp = PendingOp.from(row.textOrNull("pending_op")),
    )
}

private fun toImage(row: SqlRow) = ImageAttachment(
    remoteUrl = row.textOrNull("image_url"),
    localPath = row.textOrNull("image_path"),
    pendingSource = row.textOrNull("image_source"),
    width = row.intOrNull("image_width"),
    height = row.intOrNull("image_height"),
    fileSize = row.longOrNull("image_size"),
)

private fun toReply(messageId: String, row: SqlRow): ReplySnapshot {
    val type = MessageType.from(row.textOrNull("reply_type"))
    val quotedBody = row.textOrNull("quoted_body")
    return ReplySnapshot(
        messageId = messageId,
        senderId = row.textOrNull("reply_sender_id").orEmpty(),
        senderName = row.textOrNull("reply_sender_name") ?: "Participante",
        type = type,
        preview = when {
            row.flag("quoted_is_deleted") -> "Mensagem apagada"
            quotedBody != null -> replyPreview(type, quotedBody)
            else -> row.textOrNull("reply_preview") ?: replyPreview(type, "")
        },
    )
}
