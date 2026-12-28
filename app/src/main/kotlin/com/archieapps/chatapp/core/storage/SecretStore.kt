package com.archieapps.chatapp.core.storage

import com.archieapps.chatapp.core.crypto.AES_KEY_BYTES
import com.archieapps.chatapp.core.crypto.AesGcm
import com.archieapps.chatapp.core.crypto.GCM_IV_BYTES
import com.archieapps.chatapp.core.crypto.fromBase64
import com.archieapps.chatapp.core.crypto.randomBytes
import com.archieapps.chatapp.core.crypto.toBase64
import java.io.IOException
import javax.crypto.AEADBadTagException

interface SecretFile {
    fun read(name: String): String?
    fun names(): Set<String>
    fun write(changes: Map<String, String?>)
    fun clear()
}

interface MasterKey {
    fun wrap(key: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray?
}

class SecretStoreException(message: String, cause: Throwable? = null) : IOException(message, cause)

class SecretStore(private val file: SecretFile, private val masterKey: MasterKey) {
    private var dataKey: ByteArray? = null

    @Synchronized
    fun get(name: String): ByteArray? {
        val key = dataKey(create = false) ?: return null
        val sealed = file.read(PREFIX + name)?.fromBase64() ?: return null
        val iv = sealed.copyOfRange(0, GCM_IV_BYTES)
        return try {
            AesGcm(key).decrypt(iv, sealed.copyOfRange(GCM_IV_BYTES, sealed.size), name.toByteArray())
        } catch (_: AEADBadTagException) {
            null
        }
    }

    @Synchronized
    fun put(name: String, value: ByteArray) {
        val key = checkNotNull(dataKey(create = true))
        val iv = randomBytes(GCM_IV_BYTES)
        val sealed = iv + AesGcm(key).encrypt(iv, value, name.toByteArray())
        file.write(mapOf(PREFIX + name to sealed.toBase64()))
    }

    @Synchronized
    fun remove(names: Collection<String>) {
        if (names.isNotEmpty()) file.write(names.associate { PREFIX + it to null })
    }

    @Synchronized
    fun names(): Set<String> {
        if (dataKey(create = false) == null) return emptySet()
        return file.names().filter { it.startsWith(PREFIX) }.mapTo(LinkedHashSet()) { it.removePrefix(PREFIX) }
    }

    private fun dataKey(create: Boolean): ByteArray? {
        dataKey?.let { return it }
        val wrapped = file.read(DATA_KEY)
        if (wrapped != null) {
            val existing = masterKey.unwrap(wrapped.fromBase64())
            if (existing != null) return existing.also { dataKey = it }
            file.clear()
        }
        if (!create) return null
        val created = randomBytes(AES_KEY_BYTES)
        file.write(mapOf(DATA_KEY to masterKey.wrap(created).toBase64()))
        dataKey = created
        return created
    }

    private companion object {
        const val DATA_KEY = "data-key"
        const val PREFIX = "secret:"
    }
}
