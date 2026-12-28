package com.archieapps.chatapp.data.push

import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.sync.SyncValues
import com.archieapps.chatapp.data.sync.failureOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

fun interface PushTokens {
    suspend fun current(): String?
}

class PushRegistration(
    private val api: Api,
    private val session: SessionManager,
    private val values: SyncValues,
    private val tokens: PushTokens,
    private val online: StateFlow<Boolean>,
    private val foreground: StateFlow<Boolean>,
    private val scope: CoroutineScope,
) {
    private data class Attempt(val userId: String?, val online: Boolean, val foreground: Boolean, val renewal: Int)

    private val renewals = MutableStateFlow(0)

    fun start() {
        scope.launch {
            combine(session.state, online, foreground, renewals) { state, connected, shown, renewal ->
                Attempt(approvedUser(state), connected, shown, renewal)
            }.distinctUntilChanged().collectLatest { attempt ->
                if (attempt.userId != null && attempt.online) failureOf { register(attempt.userId) }
            }
        }
    }

    fun renew() = renewals.update { it + 1 }

    private suspend fun register(userId: String) {
        val token = tokens.current() ?: return
        val registered = "$userId $token"
        if (values.get(REGISTERED) == registered) return
        api.savePushToken(session.deviceId(), token)
        values.put(REGISTERED, registered)
    }

    private fun approvedUser(state: SessionState): String? =
        (state as? SessionState.SignedIn)?.session?.takeIf { it.deviceApproved == true }?.authUserId

    private companion object {
        const val REGISTERED = "push-token"
    }
}
