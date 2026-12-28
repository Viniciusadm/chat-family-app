package com.archieapps.chatapp.data.chats

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.MessageType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RemoteChat(
    val id: String,
    @SerialName("tenant_id") val tenantId: String,
    @SerialName("is_group") val isGroup: Boolean,
    val name: String,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("photo_path") val photoPath: String? = null,
    @SerialName("last_message_ciphertext") val lastMessageCiphertext: String? = null,
    @SerialName("last_message_iv") val lastMessageIv: String? = null,
    @SerialName("last_message_type") val lastMessageType: String? = null,
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("participant_ids") val participantIds: List<String> = emptyList(),
    @SerialName("read_up_to") val readUpTo: Map<String, String> = emptyMap(),
    @SerialName("unread_by") val unreadBy: Map<String, Int> = emptyMap(),
)

internal fun RemoteChat.sealedPreview(): SealedText? {
    if (lastMessageType != MessageType.TEXT.value) return null
    return SealedText(lastMessageCiphertext ?: return null, lastMessageIv ?: return null)
}

internal fun RemoteChat.toRecord(memberId: String, previewText: String?): ChatRecord {
    val sentAt = parseTimestamp(lastMessageAt).takeIf { lastMessageType != null }
    return ChatRecord(
        id = id,
        tenantId = tenantId,
        participants = participantIds,
        isGroup = isGroup,
        name = name,
        photoUrl = photoUrl,
        photoPath = photoPath,
        unreadCount = unreadBy[memberId] ?: 0,
        readUpTo = readUpTo.mapNotNull { (id, value) -> parseTimestamp(value)?.let { id to it } }.toMap(),
        preview = sentAt?.let {
            PreviewRecord(previewText, MessageType.from(lastMessageType), it, lastMessageCiphertext, lastMessageIv)
        },
        updatedAt = parseTimestamp(updatedAt),
    )
}
