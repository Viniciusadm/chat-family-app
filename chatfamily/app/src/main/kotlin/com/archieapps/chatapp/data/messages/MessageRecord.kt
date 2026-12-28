package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.core.database.SqlConnection
import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.core.database.WriteTransaction
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingOp

internal data class MessageRecord(
    val id: String,
    val chatId: String,
    val senderId: String,
    val type: MessageType,
    val status: MessageStatus,
    val createdAt: Long,
    val body: String? = null,
    val originalBody: String? = null,
    val ciphertext: String? = null,
    val iv: String? = null,
    val encVersion: Int? = null,
    val audioUrl: String? = null,
    val audioPath: String? = null,
    val audioDuration: Double? = null,
    val imageUrl: String? = null,
    val imagePath: String? = null,
    val imageSource: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val imageSize: Long? = null,
    val replyId: String? = null,
    val replySenderId: String? = null,
    val replySenderName: String? = null,
    val replyType: MessageType? = null,
    val replyPreview: String? = null,
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val pendingOp: PendingOp? = null,
    val opAttempts: Int = 0,
    val updatedAt: Long? = null,
) {
    val localFiles: List<String> get() = listOfNotNull(audioPath, imagePath, imageSource)

    val awaitsUpload: Boolean
        get() = !isDeleted && when (type) {
            MessageType.TEXT -> false
            MessageType.AUDIO -> audioUrl == null
            MessageType.IMAGE -> imageUrl == null
        }

    fun withEditMadeWhileSending(sentBody: String?): MessageRecord {
        if (type != MessageType.TEXT || isDeleted || body == sentBody) return this
        return copy(
            originalBody = sentBody,
            isEdited = true,
            editedAt = updatedAt ?: createdAt,
            pendingOp = PendingOp.UPDATE,
            opAttempts = 0,
        )
    }

    fun withoutContent() = copy(
        body = null,
        originalBody = null,
        ciphertext = null,
        iv = null,
        encVersion = null,
        audioUrl = null,
        audioPath = null,
        audioDuration = null,
        imageUrl = null,
        imagePath = null,
        imageSource = null,
        imageWidth = null,
        imageHeight = null,
        imageSize = null,
        replyPreview = null,
        pendingOp = null,
        opAttempts = 0,
    )
}

internal fun Message.toRecord() = MessageRecord(
    id = id,
    chatId = chatId,
    senderId = senderId,
    type = type,
    status = status,
    createdAt = createdAt,
    body = content.takeIf { type == MessageType.TEXT },
    audioUrl = audio?.remoteUrl,
    audioPath = audio?.localPath,
    audioDuration = audio?.durationSeconds,
    imageUrl = image?.remoteUrl,
    imagePath = image?.localPath,
    imageSource = image?.pendingSource,
    imageWidth = image?.width,
    imageHeight = image?.height,
    imageSize = image?.fileSize,
    replyId = replyTo?.messageId,
    replySenderId = replyTo?.senderId,
    replySenderName = replyTo?.senderName,
    replyType = replyTo?.type,
    replyPreview = replyTo?.preview?.ifEmpty { null },
)

internal fun mergeMessage(existing: MessageRecord?, incoming: MessageRecord): MessageRecord {
    if (existing == null) return if (incoming.isDeleted) incoming.withoutContent() else incoming
    val deletionSettled = existing.isDeleted && existing.pendingOp == null
    if (incoming.isDeleted || deletionSettled) {
        return existing.withoutContent().copy(
            status = MessageStatus.SENT,
            createdAt = incoming.createdAt,
            isDeleted = true,
            deletedAt = incoming.deletedAt ?: existing.deletedAt,
        )
    }
    val pending = existing.pendingOp != null
    if (existing.status != MessageStatus.SENT && incoming.body != null && existing.body != null && existing.body != incoming.body) {
        val delivered = mergeMessage(existing.copy(status = MessageStatus.SENT, body = incoming.body), incoming)
        return delivered.copy(body = existing.body).withEditMadeWhileSending(incoming.body)
    }
    return existing.copy(
        chatId = incoming.chatId,
        senderId = incoming.senderId,
        type = incoming.type,
        status = if (incoming.awaitsUpload) existing.status else incoming.status,
        createdAt = incoming.createdAt,
        body = if (pending) existing.body else incoming.body ?: existing.body,
        ciphertext = incoming.ciphertext ?: existing.ciphertext,
        iv = incoming.iv ?: existing.iv,
        encVersion = incoming.encVersion ?: existing.encVersion,
        audioUrl = incoming.audioUrl ?: existing.audioUrl,
        audioPath = incoming.audioPath ?: existing.audioPath,
        audioDuration = incoming.audioDuration ?: existing.audioDuration,
        imageUrl = incoming.imageUrl ?: existing.imageUrl,
        imagePath = incoming.imagePath ?: existing.imagePath,
        imageSource = incoming.imageSource ?: existing.imageSource,
        imageWidth = incoming.imageWidth ?: existing.imageWidth,
        imageHeight = incoming.imageHeight ?: existing.imageHeight,
        imageSize = incoming.imageSize ?: existing.imageSize,
        replyId = incoming.replyId ?: existing.replyId,
        replySenderId = incoming.replySenderId ?: existing.replySenderId,
        replySenderName = incoming.replySenderName ?: existing.replySenderName,
        replyType = incoming.replyType ?: existing.replyType,
        replyPreview = incoming.replyPreview ?: existing.replyPreview,
        isEdited = if (pending) existing.isEdited else incoming.isEdited,
        editedAt = if (pending) existing.editedAt else incoming.editedAt ?: existing.editedAt,
    )
}

private val columns = listOf(
    "id", "chat_id", "sender_id", "type", "status", "created_at", "body", "search_text", "original_body",
    "ciphertext", "iv", "enc_version", "audio_url", "audio_path", "audio_duration", "image_url", "image_path",
    "image_source", "image_width", "image_height", "image_size", "reply_id", "reply_sender_id",
    "reply_sender_name", "reply_type", "reply_preview", "is_edited", "edited_at", "is_deleted", "deleted_at",
    "pending_op", "op_attempts", "updated_at",
)

private val insertSql =
    "INSERT INTO messages (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})"

private val updateSql = "UPDATE messages SET ${columns.joinToString { "$it = ?" }} WHERE id = ?"

private fun MessageRecord.values(): Array<Any?> = arrayOf(
    id, chatId, senderId, type.value, status.value, createdAt, body, body?.let(::normalize), originalBody,
    ciphertext, iv, encVersion, audioUrl, audioPath, audioDuration, imageUrl, imagePath,
    imageSource, imageWidth, imageHeight, imageSize, replyId, replySenderId,
    replySenderName, replyType?.value, replyPreview, isEdited, editedAt, isDeleted, deletedAt,
    pendingOp?.value, opAttempts, updatedAt,
)

internal fun toMessageRecord(row: SqlRow) = MessageRecord(
    id = row.text("id"),
    chatId = row.text("chat_id"),
    senderId = row.text("sender_id"),
    type = MessageType.from(row.text("type")),
    status = MessageStatus.from(row.text("status")),
    createdAt = row.long("created_at"),
    body = row.textOrNull("body"),
    originalBody = row.textOrNull("original_body"),
    ciphertext = row.textOrNull("ciphertext"),
    iv = row.textOrNull("iv"),
    encVersion = row.intOrNull("enc_version"),
    audioUrl = row.textOrNull("audio_url"),
    audioPath = row.textOrNull("audio_path"),
    audioDuration = row.doubleOrNull("audio_duration"),
    imageUrl = row.textOrNull("image_url"),
    imagePath = row.textOrNull("image_path"),
    imageSource = row.textOrNull("image_source"),
    imageWidth = row.intOrNull("image_width"),
    imageHeight = row.intOrNull("image_height"),
    imageSize = row.longOrNull("image_size"),
    replyId = row.textOrNull("reply_id"),
    replySenderId = row.textOrNull("reply_sender_id"),
    replySenderName = row.textOrNull("reply_sender_name"),
    replyType = row.textOrNull("reply_type")?.let(MessageType::from),
    replyPreview = row.textOrNull("reply_preview"),
    isEdited = row.flag("is_edited"),
    editedAt = row.longOrNull("edited_at"),
    isDeleted = row.flag("is_deleted"),
    deletedAt = row.longOrNull("deleted_at"),
    pendingOp = PendingOp.from(row.textOrNull("pending_op")),
    opAttempts = row.int("op_attempts"),
    updatedAt = row.longOrNull("updated_at"),
)

internal fun SqlConnection.findMessage(id: String): MessageRecord? =
    first("SELECT * FROM messages WHERE id = ?", id, map = ::toMessageRecord)

internal fun WriteTransaction.insertMessage(record: MessageRecord) = execute(insertSql, *record.values())

internal fun WriteTransaction.updateMessage(record: MessageRecord) = execute(updateSql, *record.values(), record.id)
