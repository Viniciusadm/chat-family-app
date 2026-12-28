package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RemoteMessage(
    val id: String,
    @SerialName("sender_member_id") val senderMemberId: String,
    val type: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    val ciphertext: String? = null,
    val iv: String? = null,
    @SerialName("enc_version") val encVersion: Int? = null,
    @SerialName("audio_url") val audioUrl: String? = null,
    @SerialName("audio_duration") val audioDuration: Double? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("image_width") val imageWidth: Int? = null,
    @SerialName("image_height") val imageHeight: Int? = null,
    @SerialName("image_file_size") val imageFileSize: Long? = null,
    @SerialName("reply_to_message_id") val replyToMessageId: String? = null,
    @SerialName("reply_to_sender_id") val replyToSenderId: String? = null,
    @SerialName("reply_to_sender_name") val replyToSenderName: String? = null,
    @SerialName("reply_to_type") val replyToType: String? = null,
    @SerialName("edited_at") val editedAt: String? = null,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

internal fun RemoteMessage.sealedText(): SealedText? {
    if (MessageType.from(type) != MessageType.TEXT || isDeleted) return null
    return SealedText(ciphertext ?: return null, iv ?: return null)
}

internal fun RemoteMessage.toRecord(chatId: String, body: String?): MessageRecord? {
    val kind = MessageType.from(type)
    val isAudio = kind == MessageType.AUDIO
    val isImage = kind == MessageType.IMAGE
    return MessageRecord(
        id = id,
        chatId = chatId,
        senderId = senderMemberId,
        type = kind,
        status = if (isAudio && audioUrl == null && !isDeleted) MessageStatus.FAILED else MessageStatus.SENT,
        createdAt = parseTimestamp(createdAt) ?: return null,
        body = body,
        ciphertext = ciphertext,
        iv = iv,
        encVersion = encVersion,
        audioUrl = audioUrl.takeIf { isAudio },
        audioDuration = audioDuration.takeIf { isAudio },
        imageUrl = imageUrl.takeIf { isImage },
        imageWidth = imageWidth.takeIf { isImage },
        imageHeight = imageHeight.takeIf { isImage },
        imageSize = imageFileSize.takeIf { isImage },
        replyId = replyToMessageId,
        replySenderId = replyToSenderId.takeIf { replyToMessageId != null },
        replySenderName = replyToSenderName.takeIf { replyToMessageId != null },
        replyType = MessageType.from(replyToType).takeIf { replyToMessageId != null },
        isEdited = editedAt != null,
        editedAt = parseTimestamp(editedAt),
        isDeleted = isDeleted,
        deletedAt = parseTimestamp(deletedAt),
    )
}
