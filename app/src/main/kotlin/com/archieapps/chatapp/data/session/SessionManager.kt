package com.archieapps.chatapp.data.session

import com.archieapps.chatapp.core.network.ApiClient
import com.archieapps.chatapp.core.network.ApiException
import com.archieapps.chatapp.core.network.SessionSignal
import com.archieapps.chatapp.core.network.TokenStore
import com.archieapps.chatapp.core.network.Tokens
import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Session
import com.archieapps.chatapp.data.keys.DeviceIdentity
import com.archieapps.chatapp.data.keys.KeyRepository
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.remote.SignInResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

enum class SignOutReason { ACCOUNT_DELETED, SESSION_ENDED }

sealed interface SessionState {
    data object Loading : SessionState
    data class SignedOut(val reason: SignOutReason? = null) : SessionState
    data class SignedIn(val session: Session, val verified: Boolean) : SessionState
}

class SessionManager(
    client: ApiClient,
    private val api: Api,
    private val tokens: TokenStore,
    private val sessions: SessionRepository,
    private val keys: KeyRepository,
    private val wiper: LocalDataWiper,
    private val scope: CoroutineScope,
) {
    private val current = MutableStateFlow<SessionState>(SessionState.Loading)
    private val transition = Mutex()
    private val signals = client.signals

    @Volatile
    private var device: DeviceIdentity? = null

    var finishWork: suspend () -> Unit = {}
    var stopWork: suspend () -> Unit = {}

    val state: StateFlow<SessionState> = current.asStateFlow()

    fun start() {
        scope.launch { restore() }
        scope.launch {
            signals.collect { signal ->
                when (signal) {
                    is SessionSignal.Rejected -> end(reasonFor(signal.reason))
                    SessionSignal.DeviceInactive -> ignoringNetworkErrors { checkDevice() }
                }
            }
        }
    }

    fun activeUser(): AppUser? = signedIn()?.session?.takeIf { it.deviceApproved == true }?.user

    suspend fun deviceId(): String = identity().id

    suspend fun login(email: String, password: String) = signIn(approved = true) { api.login(email, password, it) }

    suspend fun register(email: String, password: String, name: String) =
        signIn(approved = true) { api.register(email, password, name, it) }

    suspend fun acceptInvite(code: String, email: String, password: String) =
        signIn(approved = true) { api.acceptInvite(code, email, password, it) }

    suspend fun childLogin(code: String) = signIn(approved = false) { api.childLogin(code, it) }

    suspend fun logout() {
        finishWork()
        withTimeoutOrNull(LOGOUT_TIMEOUT) { ignoringNetworkErrors { api.logout() } }
        end(null).join()
    }

    suspend fun verify() {
        val before = signedIn()?.session ?: return
        val me = api.me()
        transition.withLock {
            if (signedIn()?.session?.authUserId != before.authUserId) return
            publish(Session(me.id, me.toUser(), deviceApproved = true), verified = true)
        }
    }

    suspend fun checkDevice() {
        val session = signedIn()?.session ?: return
        val status = try {
            api.deviceStatus(deviceId())
        } catch (error: ApiException) {
            if (error.status != 403 && error.status != 404) throw error
            end(SignOutReason.SESSION_ENDED)
            return
        }
        val approved = status.approved && status.active
        if (!approved && status.reason != null) {
            end(if (status.reason == "account_deleted") SignOutReason.ACCOUNT_DELETED else SignOutReason.SESSION_ENDED)
            return
        }
        transition.withLock {
            val latest = signedIn() ?: return
            if (latest.session.authUserId != session.authUserId || latest.session.deviceApproved == approved) return
            publish(latest.session.copy(deviceApproved = approved), latest.verified)
        }
    }

    suspend fun updatePhoto(url: String?, path: String?): Unit = transition.withLock {
        val latest = signedIn() ?: return
        val user = latest.session.user.copy(photoUrl = url, photoPath = path)
        publish(latest.session.copy(user = user), latest.verified)
    }

    private suspend fun restore() = transition.withLock {
        val session = sessions.lastSession()
        val hasTokens = try {
            tokens.current() != null
        } catch (_: IOException) {
            session != null
        }
        current.value = if (session != null && hasTokens) {
            SessionState.SignedIn(session, verified = false)
        } else {
            SessionState.SignedOut()
        }
    }

    private suspend fun signIn(approved: Boolean, request: suspend (DeviceIdentity) -> SignInResponse) {
        transition.withLock {
            val response = request(identity())
            withContext(NonCancellable) {
                val previous = sessions.lastSession()
                if (previous != null && previous.authUserId != response.user.id) wiper.wipe()
                tokens.save(Tokens(response.accessToken, response.refreshToken))
                publish(Session(response.user.id, response.user.toUser(), approved), verified = true)
            }
        }
    }

    private fun end(reason: SignOutReason?) = scope.launch {
        transition.withLock {
            if (signedIn() == null) return@withLock
            current.value = SessionState.Loading
            try {
                stopWork()
                tokens.clear()
            } finally {
                try {
                    wiper.wipe()
                } finally {
                    current.value = SessionState.SignedOut(reason)
                }
            }
        }
    }

    private suspend fun publish(session: Session, verified: Boolean) {
        sessions.save(session)
        current.value = SessionState.SignedIn(session, verified)
    }

    private suspend fun identity(): DeviceIdentity = device ?: keys.deviceIdentity().also { device = it }

    private fun signedIn(): SessionState.SignedIn? = current.value as? SessionState.SignedIn

    private fun reasonFor(message: String): SignOutReason =
        if ("user deleted" in message.lowercase()) SignOutReason.ACCOUNT_DELETED else SignOutReason.SESSION_ENDED

    private companion object {
        const val LOGOUT_TIMEOUT = 5_000L
    }
}
