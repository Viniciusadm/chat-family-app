package com.archieapps.chatapp.data.keys

import com.archieapps.chatapp.core.crypto.AES_KEY_BYTES
import com.archieapps.chatapp.core.crypto.AesGcm
import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.checkPasswordVerifier
import com.archieapps.chatapp.core.crypto.deriveKeyFromPassword
import com.archieapps.chatapp.core.crypto.generatePasswordSalt
import com.archieapps.chatapp.core.crypto.makePasswordVerifier
import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.core.network.isRefusal
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.remote.PasswordSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicInteger

sealed interface BackupProgress {
    data object Deriving : BackupProgress
    data class Saving(val done: Int, val total: Int) : BackupProgress
    data class Restoring(val done: Int, val total: Int) : BackupProgress
}

data class BackupState(
    val hasPassword: Boolean = false,
    val unlocked: Boolean = false,
    val needsRestore: Boolean = false,
    val progress: BackupProgress? = null,
)

enum class UnlockResult { DONE, WRONG_PASSWORD, NO_PASSWORD }

sealed interface RestoreResult {
    data class Restored(val unreadable: Int) : RestoreResult
    data object WrongPassword : RestoreResult
    data object NoPassword : RestoreResult
    data object NoBackups : RestoreResult
}

class PasswordAlreadySetException : IOException("Password already configured")

class KeyBackup(
    private val api: Api,
    private val keys: KeyRepository,
    private val exchange: KeyExchange,
    private val scope: CoroutineScope,
) {
    private val current = MutableStateFlow(BackupState())
    private val working = Mutex()
    private var dismissed = false

    @Volatile
    private var masterKey: ByteArray? = null

    val state: StateFlow<BackupState> = current.asStateFlow()

    suspend fun refresh() {
        ignoringNetworkErrors {
            working.withLock {
                val hasPassword = api.passwordSettings() != null
                val missing = hasPassword && masterKey == null && !dismissed &&
                    api.keyBackups().keys.any { keys.conversationKey(it) == null }
                current.update { it.copy(hasPassword = hasPassword, needsRestore = missing) }
            }
        }
    }

    suspend fun create(password: String) = tracked {
        if (api.passwordSettings() != null) throw PasswordAlreadySetException()
        val salt = generatePasswordSalt()
        val key = derive(password, salt)
        saveLocalKeys(key)
        api.savePasswordSettings(PasswordSettings(salt, makePasswordVerifier(key)))
        opened(key)
    }

    suspend fun change(oldPassword: String, newPassword: String): UnlockResult = tracked {
        val settings = api.passwordSettings() ?: return@tracked UnlockResult.NO_PASSWORD
        val oldKey = derive(oldPassword, settings.salt)
        if (!checkPasswordVerifier(oldKey, settings.verifier)) return@tracked UnlockResult.WRONG_PASSWORD
        val salt = generatePasswordSalt()
        val newKey = derive(newPassword, salt)
        rewrap(oldKey, newKey) { publish(PasswordSettings(salt, makePasswordVerifier(newKey))) }
        opened(newKey)
        saveMissingKeys()
        UnlockResult.DONE
    }

    suspend fun unlock(password: String): UnlockResult = working.withLock {
        val settings = api.passwordSettings() ?: return@withLock UnlockResult.NO_PASSWORD
        val key = withContext(Dispatchers.Default) { deriveKeyFromPassword(password, settings.salt) }
        if (!checkPasswordVerifier(key, settings.verifier)) return@withLock UnlockResult.WRONG_PASSWORD
        opened(key)
        saveMissingKeys()
        UnlockResult.DONE
    }

    suspend fun restore(password: String): RestoreResult = tracked {
        val settings = api.passwordSettings() ?: return@tracked RestoreResult.NoPassword
        val key = derive(password, settings.salt)
        if (!checkPasswordVerifier(key, settings.verifier)) return@tracked RestoreResult.WrongPassword
        val backups = api.keyBackups()
        if (backups.isEmpty()) {
            opened(key)
            return@tracked RestoreResult.NoBackups
        }
        var unreadable = 0
        backups.entries.forEachIndexed { index, (chatId, sealed) ->
            report(BackupProgress.Restoring(index, backups.size))
            val conversationKey = open(key, sealed)
            if (conversationKey == null) unreadable++ else exchange.restore(chatId, conversationKey)
        }
        opened(key)
        saveMissingKeys()
        RestoreResult.Restored(unreadable)
    }

    suspend fun disable() = working.withLock {
        api.deleteKeyBackups()
        api.deletePasswordSettings()
        masterKey = null
        current.value = BackupState()
    }

    fun lock() {
        masterKey = null
        current.update { it.copy(unlocked = false) }
    }

    fun dismissRestore() {
        dismissed = true
        current.update { it.copy(needsRestore = false) }
    }

    fun enqueue(chatId: String) {
        if (masterKey == null && !working.isLocked) return
        scope.launch {
            ignoringNetworkErrors {
                working.withLock { masterKey?.let { saveKey(it, chatId) } }
            }
        }
    }

    suspend fun awaitIdle() = working.withLock {}

    suspend fun reset() = working.withLock {
        masterKey = null
        dismissed = false
        current.value = BackupState()
    }

    private suspend fun <T> tracked(block: suspend () -> T): T = working.withLock {
        try {
            report(BackupProgress.Deriving)
            block()
        } finally {
            current.update { it.copy(progress = null) }
        }
    }

    private fun report(progress: BackupProgress) = current.update { it.copy(progress = progress) }

    private fun opened(key: ByteArray) {
        masterKey = key
        current.update { it.copy(hasPassword = true, unlocked = true, needsRestore = false) }
    }

    private suspend fun derive(password: String, salt: String): ByteArray =
        withContext(Dispatchers.Default) { deriveKeyFromPassword(password, salt) }

    private suspend fun publish(settings: PasswordSettings) {
        try {
            api.savePasswordSettings(settings)
        } catch (error: IOException) {
            val published = ignoringNetworkErrors { api.passwordSettings() }
            if (published?.salt != settings.salt) throw error
        }
    }

    private suspend fun rewrap(oldKey: ByteArray, newKey: ByteArray, publishSettings: suspend () -> Unit) {
        val backups = api.keyBackups().mapNotNull { (chatId, sealed) -> open(oldKey, sealed)?.let { chatId to it } }
        val attempted = ArrayList<Pair<String, ByteArray>>()
        try {
            backups.forEachIndexed { index, backup ->
                report(BackupProgress.Saving(index, backups.size))
                attempted.add(backup)
                saveUnlessRefused(newKey, backup.first, backup.second)
            }
            publishSettings()
        } catch (error: IOException) {
            for ((chatId, key) in attempted) ignoringNetworkErrors { saveUnlessRefused(oldKey, chatId, key) }
            throw error
        }
    }

    private fun saveMissingKeys() {
        scope.launch {
            ignoringNetworkErrors {
                working.withLock {
                    val key = masterKey ?: return@withLock
                    val saved = api.keyBackups().keys
                    saveLocalKeys(key) { it !in saved }
                }
            }
        }
    }

    private suspend fun saveLocalKeys(key: ByteArray, wanted: (chatId: String) -> Boolean = { true }) {
        val chatIds = keys.conversationIds().filter(wanted)
        val done = AtomicInteger()
        val slots = Semaphore(PARALLEL_BACKUPS)
        coroutineScope {
            chatIds.map { chatId ->
                async {
                    slots.withPermit { saveKey(key, chatId) }
                    if (current.value.progress != null) report(BackupProgress.Saving(done.incrementAndGet(), chatIds.size))
                }
            }.awaitAll()
        }
    }

    private suspend fun saveKey(masterKey: ByteArray, chatId: String) {
        keys.conversationKey(chatId)?.let { saveUnlessRefused(masterKey, chatId, it) }
    }

    private suspend fun saveUnlessRefused(masterKey: ByteArray, chatId: String, key: ByteArray) {
        try {
            api.saveKeyBackup(chatId, AesGcm(masterKey).seal(key))
        } catch (error: IOException) {
            if (!error.isRefusal) throw error
        }
    }

    private fun open(masterKey: ByteArray, sealed: SealedText): ByteArray? = try {
        AesGcm(masterKey).open(sealed).takeIf { it.size == AES_KEY_BYTES }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val PARALLEL_BACKUPS = 8
    }
}
