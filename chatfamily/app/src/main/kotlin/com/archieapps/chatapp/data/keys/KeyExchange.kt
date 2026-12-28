package com.archieapps.chatapp.data.keys

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.decryptText
import com.archieapps.chatapp.core.crypto.generateConversationKey
import com.archieapps.chatapp.core.crypto.toBase64
import com.archieapps.chatapp.core.crypto.unwrapKeyFromShare
import com.archieapps.chatapp.core.crypto.wrapKeyForDevice
import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.core.network.isRefusal
import com.archieapps.chatapp.data.messages.MessageRepository
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.remote.KeyRecipient
import com.archieapps.chatapp.data.remote.RemoteKeyShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class KeyExchange(
    private val api: Api,
    private val keys: KeyRepository,
    private val messages: MessageRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private enum class Delivery { DONE, SKIPPED, FAILED }

    private class CachedShares(val fetchedAt: Long, val shares: Map<String, RemoteKeyShare>)

    private val chatLocks = ConcurrentHashMap<String, Mutex>()
    private val distributedAt = ConcurrentHashMap<String, Long>()
    private val incomplete: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val sharesLock = Mutex()

    var onKeySaved: (chatId: String) -> Unit = {}

    @Volatile
    private var cachedShares: CachedShares? = null

    @Volatile
    private var generation = 0

    suspend fun repair(chatId: String) = locked(chatId) { repairKey(chatId) }

    suspend fun restore(chatId: String, key: ByteArray) = locked(chatId) {
        if (!accepts(chatId, keys.conversationKey(chatId), key)) return@locked
        keys.saveConversationKey(chatId, key)
        messages.decryptStored(chatId)
    }

    suspend fun prepare(chatId: String, canCreate: Boolean): Boolean = locked(chatId) {
        if (keys.conversationKey(chatId) != null) {
            ignoringNetworkErrors { repairKey(chatId) }
            return@locked true
        }
        repairKey(chatId)
        if (keys.conversationKey(chatId) != null) return@locked true
        if (!canCreate) return@locked false
        if (api.claimKey(chatId)) {
            save(chatId, generateConversationKey())
            return@locked true
        }
        invalidateShares()
        repairKey(chatId)
        keys.conversationKey(chatId) != null
    }

    suspend fun importShares(): Set<String> {
        val imported = LinkedHashSet<String>()
        for (chatId in shares().keys) {
            val saved = locked(chatId) {
                if (keys.conversationKey(chatId) != null) return@locked false
                repairKey(chatId)
                keys.conversationKey(chatId) != null
            }
            if (saved) imported.add(chatId)
        }
        return imported
    }

    suspend fun distribute(chatId: String) = locked(chatId) {
        val checkedAt = distributedAt[chatId]
        if (checkedAt != null && now() - checkedAt < RECIPIENTS_TTL) return@locked
        val key = keys.conversationKey(chatId) ?: return@locked
        val startedAt = generation
        val fingerprint = fingerprint(key)
        val served = keys.shareRecipients(chatId)?.takeIf { it.keyFingerprint == fingerprint }?.deviceIds.orEmpty()
        val recipients = api.keyRecipients(chatId)
        val results = coroutineScope {
            recipients.filter { it.id !in served }
                .map { device -> async { device.id to deliver(chatId, device, key) } }
                .awaitAll()
                .toMap()
        }
        if (startedAt != generation) return@locked
        val nowServed = recipients.map { it.id }.filterTo(LinkedHashSet()) { it in served || results[it] == Delivery.DONE }
        if (nowServed != served) keys.saveShareRecipients(chatId, ShareRecipients(fingerprint, nowServed))
        if (Delivery.FAILED in results.values) {
            incomplete.add(chatId)
        } else {
            incomplete.remove(chatId)
            distributedAt[chatId] = now()
        }
    }

    suspend fun offer(chatIds: Collection<String>) {
        incomplete.addAll(chatIds)
        for (chatId in chatIds) {
            prepare(chatId, canCreate = true)
            distribute(chatId)
        }
    }

    suspend fun resumeDistribution() {
        for (chatId in incomplete.toList()) distribute(chatId)
    }

    fun invalidateShares() {
        cachedShares = null
    }

    fun recipientsChanged(chatId: String?) {
        if (chatId == null) distributedAt.clear() else distributedAt.remove(chatId)
    }

    suspend fun devicesChanged() {
        generation++
        distributedAt.clear()
        keys.forgetShareRecipients()
    }

    fun reset() {
        generation++
        cachedShares = null
        distributedAt.clear()
        incomplete.clear()
    }

    private suspend fun <T> locked(chatId: String, block: suspend () -> T): T =
        chatLocks.getOrPut(chatId, ::Mutex).withLock { block() }

    private suspend fun repairKey(chatId: String) {
        val existing = keys.conversationKey(chatId)
        if (existing != null && messages.undecrypted(chatId).isEmpty()) return
        if (existing != null && messages.decryptStored(chatId) > 0) return
        val share = shares()[chatId] ?: return
        val candidate = keys.devicePrivateKey()?.let { unwrap(it, share) } ?: return
        if (accepts(chatId, existing, candidate)) save(chatId, candidate)
    }

    private suspend fun accepts(chatId: String, existing: ByteArray?, candidate: ByteArray): Boolean {
        if (existing == null) return true
        if (candidate.contentEquals(existing)) return false
        return withContext(Dispatchers.Default) { messages.undecrypted(chatId).any { opens(candidate, it) } }
    }

    private suspend fun save(chatId: String, key: ByteArray) {
        keys.saveConversationKey(chatId, key)
        messages.decryptStored(chatId)
        onKeySaved(chatId)
    }

    private suspend fun shares(): Map<String, RemoteKeyShare> = sharesLock.withLock {
        cachedShares?.takeIf { now() - it.fetchedAt < SHARES_TTL }?.let { return@withLock it.shares }
        val fetched = api.keyShares(keys.deviceIdentity().id).associateBy { it.chatId }
        cachedShares = CachedShares(now(), fetched)
        fetched
    }

    private suspend fun deliver(chatId: String, device: KeyRecipient, key: ByteArray): Delivery {
        val wrapped = try {
            withContext(Dispatchers.Default) { wrapKeyForDevice(device.publicKey ?: return@withContext null, key) }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (wrapped == null) return Delivery.SKIPPED
        return try {
            api.saveKeyShare(chatId, device.id, wrapped)
            Delivery.DONE
        } catch (error: IOException) {
            if (error.isRefusal) Delivery.SKIPPED else Delivery.FAILED
        }
    }

    private fun unwrap(privateKey: ByteArray, share: RemoteKeyShare): ByteArray? = try {
        unwrapKeyFromShare(privateKey, share.toWrappedKey())
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun opens(key: ByteArray, sealed: SealedText): Boolean = try {
        decryptText(key, sealed)
        true
    } catch (_: GeneralSecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun fingerprint(key: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(key).copyOf(FINGERPRINT_BYTES).toBase64()

    private companion object {
        const val RECIPIENTS_TTL = 3 * 60_000L
        const val SHARES_TTL = 30_000L
        const val FINGERPRINT_BYTES = 16
    }
}
