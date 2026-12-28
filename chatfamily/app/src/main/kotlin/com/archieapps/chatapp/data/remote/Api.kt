package com.archieapps.chatapp.data.remote

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.WrappedKey
import com.archieapps.chatapp.core.network.ApiClient
import com.archieapps.chatapp.core.realtime.RealtimeEvent
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Member
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.chats.RemoteChat
import com.archieapps.chatapp.data.keys.DeviceIdentity
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.messages.ENC_VERSION
import com.archieapps.chatapp.data.messages.RemoteMessage
import com.archieapps.chatapp.data.reactions.RemoteReaction
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.time.Instant

@Serializable
data class RemoteUser(
    val id: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("tenant_id") val tenantId: String,
    val name: String,
    val role: String,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("photo_path") val photoPath: String? = null,
) {
    fun toUser() = AppUser(memberId, tenantId, name, UserRole.from(role), photoUrl, photoPath)
}

@Serializable
data class SignInResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    val user: RemoteUser,
)

@Serializable
private data class PushTokenRequest(
    @SerialName("device_id") val deviceId: String,
    @SerialName("push_token") val pushToken: String,
)

@Serializable
data class DeviceStatus(val approved: Boolean, val active: Boolean, val reason: String? = null)

@Serializable
data class KeyRecipient(val id: String, @SerialName("public_key") val publicKey: String? = null)

@Serializable
data class RemoteKeyShare(
    @SerialName("chat_id") val chatId: String,
    @SerialName("ephemeral_public_key") val ephemeralPublicKey: String,
    val iv: String,
    val ciphertext: String,
) {
    fun toWrappedKey() = WrappedKey(ephemeralPublicKey, iv, ciphertext)
}

data class PasswordSettings(val salt: String, val verifier: SealedText)

@Serializable
data class UploadedPhoto(val url: String, val path: String? = null)

data class MessagePage(
    val before: String? = null,
    val changedAfter: String? = null,
    val changedAfterId: String? = null,
    val limit: Int,
)

class Api(private val client: ApiClient) {
    suspend fun login(email: String, password: String, device: DeviceIdentity): SignInResponse =
        signIn("auth/login", SignInRequest(email = email, password = password), device)

    suspend fun register(email: String, password: String, name: String, device: DeviceIdentity): SignInResponse =
        signIn("auth/register", SignInRequest(email = email, password = password, name = name), device)

    suspend fun childLogin(code: String, device: DeviceIdentity): SignInResponse =
        signIn("auth/child-login", SignInRequest(code = code), device)

    suspend fun acceptInvite(code: String, email: String, password: String, device: DeviceIdentity): SignInResponse =
        signIn("auth/accept-invite", SignInRequest(code = code, email = email, password = password), device)

    suspend fun logout() {
        client.send("POST", "auth/logout")
    }

    suspend fun me(): RemoteUser = client.get("auth/me")

    suspend fun deviceStatus(deviceId: String): DeviceStatus = client.get("devices/$deviceId")

    suspend fun savePushToken(deviceId: String, token: String) {
        client.send<_, JsonElement>("PATCH", "devices/$deviceId", PushTokenRequest(deviceId, token))
    }

    suspend fun chats(): List<RemoteChat> = client.get("chats")

    suspend fun chat(chatId: String): RemoteChat = client.get("chats/$chatId")

    suspend fun messages(chatId: String, page: MessagePage): List<RemoteMessage> = client.get(
        "chats/$chatId/messages",
        mapOf(
            "before" to page.before,
            "changed_after" to page.changedAfter,
            "changed_after_id" to page.changedAfterId,
            "limit" to page.limit.toString(),
        ),
    )

    suspend fun createText(chatId: String, messageId: String, sealed: SealedText, replyTo: ReplySnapshot?): Boolean =
        createMessage(chatId, messageBody(messageId, MessageType.TEXT, replyTo).sealed(sealed))

    suspend fun createAudio(chatId: String, messageId: String, duration: Double?, replyTo: ReplySnapshot?): Boolean =
        createMessage(chatId, messageBody(messageId, MessageType.AUDIO, replyTo).copy(audioDuration = duration))

    suspend fun createImage(chatId: String, messageId: String, replyTo: ReplySnapshot?): Boolean =
        createMessage(chatId, messageBody(messageId, MessageType.IMAGE, replyTo))

    suspend fun editText(chatId: String, messageId: String, sealed: SealedText) {
        client.send<_, JsonElement>("PATCH", "chats/$chatId/messages/$messageId", messageBody(messageId, MessageType.TEXT).sealed(sealed))
    }

    suspend fun deleteMessage(chatId: String, messageId: String) {
        client.send("DELETE", "chats/$chatId/messages/$messageId")
    }

    suspend fun uploadAudio(chatId: String, messageId: String, file: File): String {
        val extension = file.extension.lowercase().takeIf { it in AUDIO_TYPES } ?: "m4a"
        val name = "$messageId.$extension"
        return uploadUrl(client.upload("chats/$chatId/messages/$messageId/audio", file, name, AUDIO_TYPES.getValue(extension)))
    }

    suspend fun uploadImage(chatId: String, messageId: String, file: File): String =
        uploadUrl(client.upload("chats/$chatId/messages/$messageId/image", file, "$messageId.jpg", "image/jpeg"))

    suspend fun reactions(chatId: String): List<RemoteReaction> = client.get("chats/$chatId/reactions")

    suspend fun saveReaction(chatId: String, messageId: String, emoji: String) {
        client.send<_, JsonElement>("PUT", "chats/$chatId/messages/$messageId/reaction", ReactionRequest(emoji))
    }

    suspend fun removeReaction(chatId: String, messageId: String) {
        client.send("DELETE", "chats/$chatId/messages/$messageId/reaction")
    }

    suspend fun markRead(chatId: String, readAt: Long) {
        client.send<_, JsonElement>("POST", "chats/$chatId/read", ReadRequest(Instant.ofEpochMilli(readAt).toString()))
    }

    suspend fun members(tenantId: String): List<Member> = client.get<List<RemoteMember>>("members").map {
        Member(AppUser(it.id, tenantId, it.name, UserRole.from(it.role), it.photoUrl, it.photoPath), it.loginCode)
    }

    suspend fun createMember(name: String, role: UserRole): String =
        client.send<_, IdResponse>("POST", "members", MemberRequest(name, role.value)).id

    suspend fun deleteMember(memberId: String, withChats: Boolean) {
        client.send("DELETE", "members/$memberId", mapOf("delete_chats" to withChats.toString()))
    }

    suspend fun pendingDevices(): List<PendingDevice> = client.get<List<RemotePendingDevice>>("admin/devices/pending").map {
        PendingDevice(it.id, it.memberId, it.name, parseTimestamp(it.createdAt) ?: 0)
    }

    suspend fun approveDevice(deviceId: String) {
        client.send("POST", "admin/devices/$deviceId/approve")
    }

    suspend fun refuseDevice(deviceId: String) {
        client.send("DELETE", "admin/devices/$deviceId")
    }

    suspend fun createGroup(name: String, participants: List<String>): String =
        client.send<_, IdResponse>("POST", "chats", GroupRequest(name, true, participants)).id

    suspend fun updateGroup(chatId: String, name: String, participants: List<String>) {
        client.send<_, JsonElement>("PATCH", "chats/$chatId", GroupRequest(name, true, participants))
    }

    suspend fun deleteChat(chatId: String) {
        client.send("DELETE", "chats/$chatId")
    }

    suspend fun uploadGroupPhoto(chatId: String, file: File) {
        client.upload("chats/$chatId/photo/upload", file, "$chatId.jpg", "image/jpeg")
    }

    suspend fun deleteGroupPhoto(chatId: String) {
        client.send("DELETE", "chats/$chatId/photo")
    }

    suspend fun childMutes(): List<ChildMute> = client.get<List<RemoteMute>>("child-mutes").mapNotNull { it.toMute() }

    suspend fun muteChild(childId: String, scope: MuteScope): ChildMute? =
        client.send<_, RemoteMute>("PUT", "members/$childId/mute", MuteRequest(scope.value)).toMute()

    suspend fun unmuteChild(childId: String, scope: MuteScope) {
        client.send("DELETE", "members/$childId/mute", mapOf("scope" to scope.value))
    }

    suspend fun keyRecipients(chatId: String): List<KeyRecipient> = client.get("chats/$chatId/key-recipients")

    suspend fun saveKeyShare(chatId: String, deviceId: String, key: WrappedKey) {
        val body = KeyShareRequest(key.ephemeralPublicKey, key.iv, key.ciphertext)
        client.send<_, JsonElement>("PUT", "chats/$chatId/devices/$deviceId/key-shares", body)
    }

    suspend fun keyShares(deviceId: String): List<RemoteKeyShare> = client.get("devices/$deviceId/key-shares")

    suspend fun claimKey(chatId: String): Boolean =
        client.decode<ClaimResponse>(client.send("POST", "chats/$chatId/key-claim")).granted

    suspend fun passwordSettings(): PasswordSettings? {
        val stored = client.get<RemotePasswordSettings?>("crypto/password-settings") ?: return null
        val verifier = SealedText(stored.ciphertext ?: return null, stored.iv ?: return null)
        return PasswordSettings(stored.salt ?: return null, verifier)
    }

    suspend fun savePasswordSettings(settings: PasswordSettings) {
        val body = RemotePasswordSettings(settings.salt, settings.verifier.ciphertext, settings.verifier.iv)
        client.send<_, JsonElement>("PUT", "crypto/password-settings", body)
    }

    suspend fun deletePasswordSettings() {
        client.send("DELETE", "crypto/password-settings")
    }

    suspend fun keyBackups(): Map<String, SealedText> =
        client.get<List<RemoteKeyBackup>>("crypto/key-backups").associate { it.chatId to SealedText(it.ciphertext, it.iv) }

    suspend fun saveKeyBackup(chatId: String, key: SealedText) {
        client.send<_, JsonElement>("PUT", "crypto/key-backups/$chatId", KeyBackupRequest(key.ciphertext, key.iv, ENC_VERSION))
    }

    suspend fun deleteKeyBackups() {
        client.send("DELETE", "crypto/key-backups")
    }

    suspend fun uploadProfilePhoto(file: File): UploadedPhoto =
        client.decode(client.upload("media/profile-photo", file, "profile.jpg", "image/jpeg"))

    suspend fun deleteProfilePhoto() {
        client.send("DELETE", "media/profile-photo")
    }

    suspend fun events(after: String, limit: Int): List<RealtimeEvent> =
        client.get("realtime/events", mapOf("after" to after, "limit" to limit.toString()))

    private suspend fun signIn(path: String, request: SignInRequest, device: DeviceIdentity): SignInResponse =
        client.send("POST", path, request.copy(deviceId = device.id, publicKey = device.publicKey), authenticated = false)

    private suspend fun createMessage(chatId: String, body: MessageRequest): Boolean =
        client.send<_, CreatedResponse>("POST", "chats/$chatId/messages", body).duplicate

    private fun uploadUrl(response: String): String = client.decode<UploadResponse>(response).url

    private fun messageBody(id: String, type: MessageType, replyTo: ReplySnapshot? = null) = MessageRequest(
        id = id,
        type = type.value,
        replyToMessageId = replyTo?.messageId,
        replyToSenderId = replyTo?.senderId?.ifEmpty { null },
        replyToSenderName = replyTo?.senderName,
        replyToType = replyTo?.type?.value,
    )

    private fun MessageRequest.sealed(text: SealedText) =
        copy(ciphertext = text.ciphertext, iv = text.iv, encVersion = ENC_VERSION)

    @Serializable
    private data class SignInRequest(
        val email: String? = null,
        val password: String? = null,
        val name: String? = null,
        val code: String? = null,
        @SerialName("device_id") val deviceId: String? = null,
        @SerialName("public_key") val publicKey: String? = null,
    )

    @Serializable
    private data class MessageRequest(
        val id: String,
        val type: String,
        val ciphertext: String? = null,
        val iv: String? = null,
        @SerialName("enc_version") val encVersion: Int? = null,
        @SerialName("audio_duration") val audioDuration: Double? = null,
        @SerialName("reply_to_message_id") val replyToMessageId: String? = null,
        @SerialName("reply_to_sender_id") val replyToSenderId: String? = null,
        @SerialName("reply_to_sender_name") val replyToSenderName: String? = null,
        @SerialName("reply_to_type") val replyToType: String? = null,
    )

    @Serializable
    private data class RemotePasswordSettings(
        @SerialName("password_salt") val salt: String? = null,
        @SerialName("password_verifier_ciphertext") val ciphertext: String? = null,
        @SerialName("password_verifier_iv") val iv: String? = null,
    )

    @Serializable
    private data class RemoteKeyBackup(@SerialName("chat_id") val chatId: String, val ciphertext: String, val iv: String)

    @Serializable
    private data class KeyBackupRequest(
        val ciphertext: String,
        val iv: String,
        @SerialName("enc_version") val encVersion: Int,
    )

    @Serializable
    private data class CreatedResponse(val duplicate: Boolean = false)

    @Serializable
    private data class IdResponse(val id: String)

    @Serializable
    private data class MemberRequest(val name: String, val role: String)

    @Serializable
    private data class GroupRequest(
        val name: String,
        @SerialName("is_group") val isGroup: Boolean,
        @SerialName("participant_ids") val participants: List<String>,
    )

    @Serializable
    private data class RemotePendingDevice(
        val id: String,
        @SerialName("member_id") val memberId: String,
        val name: String,
        @SerialName("created_at") val createdAt: String,
    )

    @Serializable
    private data class UploadResponse(val url: String)

    @Serializable
    private data class ReactionRequest(val emoji: String)

    @Serializable
    private data class ReadRequest(@SerialName("read_up_to") val readUpTo: String)

    @Serializable
    private data class ClaimResponse(val granted: Boolean)

    @Serializable
    private data class KeyShareRequest(
        @SerialName("ephemeral_public_key") val ephemeralPublicKey: String,
        val iv: String,
        val ciphertext: String,
    )

    @Serializable
    private data class RemoteMember(
        val id: String,
        val name: String,
        val role: String,
        @SerialName("login_code") val loginCode: String? = null,
        @SerialName("photo_url") val photoUrl: String? = null,
        @SerialName("photo_path") val photoPath: String? = null,
    )

    @Serializable
    private data class RemoteMute(
        @SerialName("child_member_id") val childId: String,
        @SerialName("muted_by_member_id") val mutedById: String,
        val scope: String,
        @SerialName("expires_at") val expiresAt: String,
    ) {
        fun toMute(): ChildMute? = parseTimestamp(expiresAt)?.let {
            ChildMute(childId, mutedById, if (scope == MuteScope.ALL.value) MuteScope.ALL else MuteScope.DIRECT, it)
        }
    }

    @Serializable
    private data class MuteRequest(val scope: String)

    private companion object {
        val AUDIO_TYPES = mapOf(
            "aac" to "audio/aac",
            "m4a" to "audio/mp4",
            "mp3" to "audio/mpeg",
            "mp4" to "audio/mp4",
            "ogg" to "audio/ogg",
            "webm" to "audio/webm",
        )
    }
}
