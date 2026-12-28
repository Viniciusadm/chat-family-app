package com.archieapps.chatapp.data.sync

import com.archieapps.chatapp.core.realtime.RealtimeClient
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SyncTiming(val approvalPoll: Long = 5_000, val backgroundGrace: Long = 30_000)

class SyncCoordinator(
    private val session: SessionManager,
    private val outbox: Outbox,
    private val realtime: RealtimeClient,
    private val online: StateFlow<Boolean>,
    private val foreground: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    private val timing: SyncTiming,
) {
    private sealed interface Target {
        data object Idle : Target
        data object Approval : Target
        data class Sync(val user: AppUser) : Target
    }

    private val working = Mutex()
    private val visible = MutableStateFlow(false)

    fun start() {
        scope.launch {
            foreground.collectLatest { shown ->
                if (!shown) delay(timing.backgroundGrace)
                visible.value = shown
            }
        }
        scope.launch {
            combine(session.state.map(::target), online) { target, connected -> if (connected) target else Target.Idle }
                .distinctUntilChanged()
                .collectLatest { target -> if (target != Target.Idle) working.withLock { work(target) } }
        }
    }

    suspend fun awaitIdle() = working.withLock {}

    private fun target(state: SessionState): Target {
        val session = (state as? SessionState.SignedIn)?.session ?: return Target.Idle
        val user = session.user.copy(photoUrl = null, photoPath = null, name = "")
        return if (session.deviceApproved == true) Target.Sync(user) else Target.Approval
    }

    private suspend fun work(target: Target): Unit = coroutineScope {
        if (target is Target.Sync) {
            launch { outbox.run(target.user) }
            launch { failureOf { session.verify() } }
            launch { whileVisible { realtime.run() } }
        } else {
            launch { whileVisible { pollApproval() } }
        }
    }

    private suspend fun whileVisible(block: suspend () -> Unit) {
        visible.collectLatest { if (it) block() }
    }

    private suspend fun pollApproval(): Nothing {
        while (true) {
            failureOf { session.checkDevice() }
            delay(timing.approvalPoll)
        }
    }
}
