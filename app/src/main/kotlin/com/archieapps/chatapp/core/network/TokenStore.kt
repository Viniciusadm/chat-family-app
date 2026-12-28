package com.archieapps.chatapp.core.network

import com.archieapps.chatapp.core.storage.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64

@Serializable
data class Tokens(val access: String, val refresh: String) {
    fun accessExpiresAt(): Long? = try {
        val claims = String(Base64.getUrlDecoder().decode(access.split('.')[1]))
        Json.parseToJsonElement(claims).jsonObject["exp"]?.jsonPrimitive?.longOrNull?.times(1000)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}

class TokenStore(private val secrets: SecretStore) {
    private val lock = Mutex()
    private var loaded = false
    private var tokens: Tokens? = null

    suspend fun current(): Tokens? = lock.withLock { load() }

    suspend fun save(next: Tokens) = lock.withLock { store(next) }

    suspend fun replace(expected: Tokens, next: Tokens?): Boolean = lock.withLock {
        if (load() != expected) return@withLock false
        store(next)
        true
    }

    suspend fun clear() = lock.withLock { store(null) }

    private suspend fun load(): Tokens? {
        if (loaded) return tokens
        val stored = withContext(Dispatchers.IO) { secrets.get(NAME) }
        tokens = stored?.let { Json.decodeFromString<Tokens>(String(it)) }
        loaded = true
        return tokens
    }

    private suspend fun store(next: Tokens?) {
        tokens = next
        loaded = true
        withContext(Dispatchers.IO) {
            if (next == null) secrets.remove(listOf(NAME)) else secrets.put(NAME, Json.encodeToString(next).toByteArray())
        }
    }

    private companion object {
        const val NAME = "session-tokens"
    }
}
