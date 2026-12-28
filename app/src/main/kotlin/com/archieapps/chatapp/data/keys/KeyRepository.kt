package com.archieapps.chatapp.data.keys

import com.archieapps.chatapp.core.crypto.AesGcm
import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.encryptText
import com.archieapps.chatapp.core.crypto.generateDeviceKeyPair
import com.archieapps.chatapp.core.crypto.publicKeyFromPrivate
import com.archieapps.chatapp.core.crypto.toBase64
import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.core.storage.SecretStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.util.UUID

data class DeviceIdentity(val id: String, val publicKey: String)

data class ShareRecipients(val keyFingerprint: String, val deviceIds: Set<String>)

class KeyRepository(
    private val secrets: SecretStore,
    private val database: AppDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val deviceLock = Mutex()

    suspend fun conversationKey(chatId: String): ByteArray? = withContext(dispatcher) { secrets.get(CONVERSATION + chatId) }

    suspend fun saveConversationKey(chatId: String, key: ByteArray) =
        withContext(dispatcher) { secrets.put(CONVERSATION + chatId, key) }

    suspend fun removeConversationKeys(chatIds: Collection<String>) =
        withContext(dispatcher) { secrets.remove(chatIds.map { CONVERSATION + it }) }

    suspend fun removeAllConversationKeys() = removeConversationKeys(conversationIds())

    suspend fun conversationIds(): Set<String> = withContext(dispatcher) {
        secrets.names().filter { it.startsWith(CONVERSATION) }.mapTo(LinkedHashSet()) { it.removePrefix(CONVERSATION) }
    }

    suspend fun devicePrivateKey(): ByteArray? = withContext(dispatcher) { secrets.get(DEVICE) }

    suspend fun deviceIdentity(): DeviceIdentity = deviceLock.withLock {
        withContext(dispatcher) {
            val storedKey = secrets.get(DEVICE)
            val storedId = secrets.get(DEVICE_ID)
            if (storedKey != null && storedId != null) {
                return@withContext DeviceIdentity(String(storedId), publicKeyFromPrivate(storedKey).toBase64())
            }
            val pair = generateDeviceKeyPair()
            val id = UUID.randomUUID().toString()
            secrets.put(DEVICE, pair.privateKey)
            secrets.put(DEVICE_ID, id.toByteArray())
            DeviceIdentity(id, pair.publicKey.toBase64())
        }
    }

    suspend fun encrypt(chatId: String, plaintext: String): SealedText? = withContext(dispatcher) {
        secrets.get(CONVERSATION + chatId)?.let { encryptText(it, plaintext) }
    }

    suspend fun decrypt(chatId: String, sealed: List<SealedText?>): List<String?> {
        if (sealed.all { it == null }) return List(sealed.size) { null }
        return withContext(dispatcher) {
            val cipher = secrets.get(CONVERSATION + chatId)?.let { AesGcm(it) }
            sealed.map { if (cipher == null || it == null) null else cipher.openTextOrNull(it) }
        }
    }

    suspend fun shareRecipients(chatId: String): ShareRecipients? = database.read {
        first("SELECT key_fingerprint, device_ids FROM key_share_recipients WHERE chat_id = ?", chatId) {
            ShareRecipients(it.text("key_fingerprint"), Json.decodeFromString(it.text("device_ids")))
        }
    }

    suspend fun saveShareRecipients(chatId: String, recipients: ShareRecipients) = database.write {
        execute(
            "INSERT OR REPLACE INTO key_share_recipients (chat_id, key_fingerprint, device_ids) VALUES (?, ?, ?)",
            chatId,
            recipients.keyFingerprint,
            Json.encodeToString(recipients.deviceIds),
        )
    }

    suspend fun forgetShareRecipients() = database.write { execute("DELETE FROM key_share_recipients") }

    private fun AesGcm.openTextOrNull(sealed: SealedText): String? = try {
        String(open(sealed))
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val CONVERSATION = "conversation:"
        const val DEVICE = "device"
        const val DEVICE_ID = "device-id"
    }
}
