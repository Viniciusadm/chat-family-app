package com.archieapps.chatapp.ui.conversation

import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

private const val STOP_DELAY = 5_000L

fun <T> Flow<T>.whileShown(scope: CoroutineScope, initial: T): StateFlow<T> =
    stateIn(scope, SharingStarted.WhileSubscribed(STOP_DELAY), initial)

@OptIn(ExperimentalCoroutinesApi::class)
fun <T, R> Flow<T>.refreshing(next: (T, Long) -> Long, build: (T, Long) -> R): Flow<R> = transformLatest { input ->
    while (true) {
        val now = System.currentTimeMillis()
        emit(build(input, now))
        delay(maxOf(1, next(input, now) - now))
    }
}

fun AppContainer.signedInUser(): AppUser = (session.state.value as SessionState.SignedIn).session.user

fun AppContainer.memberMap(tenantId: String): Flow<Map<String, AppUser>> = data.members.changes()
    .map { data.members.members(tenantId).associate { it.user.id to it.user } }
    .distinctUntilChanged()

fun AppContainer.conversationSource(chatId: String, user: AppUser): Flow<ConversationSource> = combine(
    data.chats.changes().map { data.chats.chat(chatId) }.distinctUntilChanged(),
    session.state.map { (it as? SessionState.SignedIn)?.session?.user ?: user }.distinctUntilChanged(),
    memberMap(user.tenantId),
    sync.childMutes,
    online,
    ::ConversationSource,
).flowOn(Dispatchers.Default)

suspend fun Flow<ConversationSource>.awaitRemoval() {
    val chats = map { it.chat }
    chats.first { it != null }
    chats.first { it == null }
}
