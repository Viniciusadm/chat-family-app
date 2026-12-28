package com.archieapps.chatapp.data

enum class UserRole(val value: String) {
    ADULT("adult"),
    CHILD("child"),
    ;

    companion object {
        fun from(value: String?): UserRole = if (value == CHILD.value) CHILD else ADULT
    }
}

enum class MessageType(val value: String) {
    TEXT("text"),
    AUDIO("audio"),
    IMAGE("image"),
    ;

    companion object {
        fun from(value: String?): MessageType = entries.firstOrNull { it.value == value } ?: TEXT
    }
}

enum class MessageStatus(val value: String) {
    SENDING("sending"),
    SENT("sent"),
    FAILED("failed"),
    ;

    companion object {
        fun from(value: String?): MessageStatus = entries.firstOrNull { it.value == value } ?: SENT
    }
}

enum class PendingOp(val value: String) {
    UPDATE("update"),
    DELETE("delete"),
    ;

    companion object {
        fun from(value: String?): PendingOp? = entries.firstOrNull { it.value == value }
    }
}

data class AppUser(
    val id: String,
    val tenantId: String,
    val name: String,
    val role: UserRole,
    val photoUrl: String? = null,
    val photoPath: String? = null,
)

data class Session(val authUserId: String, val user: AppUser, val deviceApproved: Boolean?)

data class Member(val user: AppUser, val loginCode: String?)

data class PendingDevice(
    val id: String,
    val memberId: String,
    val ownerName: String,
    val createdAt: Long,
)

data class ChatPreview(val text: String?, val type: MessageType, val sentAt: Long)

data class Chat(
    val id: String,
    val tenantId: String,
    val participants: List<String>,
    val isGroup: Boolean,
    val name: String,
    val photoUrl: String? = null,
    val photoPath: String? = null,
    val unreadCount: Int = 0,
    val readUpTo: Map<String, Long> = emptyMap(),
    val lastMessage: ChatPreview? = null,
)

data class AudioAttachment(val remoteUrl: String?, val localPath: String?, val durationSeconds: Double?) {
    val source: String? get() = localPath ?: remoteUrl
}

data class ImageAttachment(
    val remoteUrl: String?,
    val localPath: String?,
    val pendingSource: String?,
    val width: Int?,
    val height: Int?,
    val fileSize: Long?,
) {
    val source: String? get() = localPath ?: remoteUrl ?: pendingSource
}

data class ReplySnapshot(
    val messageId: String,
    val senderId: String,
    val senderName: String,
    val type: MessageType,
    val preview: String,
)

data class Message(
    val id: String,
    val chatId: String,
    val senderId: String,
    val type: MessageType,
    val createdAt: Long,
    val content: String = "",
    val status: MessageStatus = MessageStatus.SENT,
    val audio: AudioAttachment? = null,
    val image: ImageAttachment? = null,
    val replyTo: ReplySnapshot? = null,
    val decryptionFailed: Boolean = false,
    val isEdited: Boolean = false,
    val editedAt: Long? = null,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val pendingOp: PendingOp? = null,
)

data class Reaction(val userId: String, val emoji: String)
