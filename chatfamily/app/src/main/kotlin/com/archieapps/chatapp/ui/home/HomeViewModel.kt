package com.archieapps.chatapp.ui.home

import android.database.sqlite.SQLiteException
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.messages.SearchResult
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

private const val STOP_DELAY = 5_000L

sealed interface SearchState {
    data object Loading : SearchState
    data object Failed : SearchState
    data class Found(val query: String, val rows: List<SearchRowState>) : SearchState
}

private class Source(val chats: List<Chat>, val members: Map<String, AppUser>, val today: LocalDate)

class HomeViewModel(
    private val data: DataLayer,
    session: SessionManager,
    private val sync: SyncEngine,
) : ViewModel() {
    private val memberId: String
    private val tenantId: String
    private val pulling = MutableStateFlow(false)

    val user: StateFlow<AppUser>
    val query = TextFieldState()
    val refreshing: StateFlow<Boolean> = pulling.asStateFlow()

    init {
        val signedIn = session.state.value as SessionState.SignedIn
        memberId = signedIn.session.user.id
        tenantId = signedIn.session.user.tenantId
        user = session.state.map { (it as? SessionState.SignedIn)?.session?.user }
            .filterNotNull()
            .whileShown(signedIn.session.user)
    }

    private val source: StateFlow<Source?> = combine(chats(), members(), days(), ::Source)
        .flowOn(Dispatchers.Default)
        .whileShown(null)

    val rows: StateFlow<List<ChatRowState>?> = source.filterNotNull()
        .map { source -> source.chats.map { chatRow(it, memberId, source.members, source.today) } }
        .flowOn(Dispatchers.Default)
        .whileShown(null)

    val search: StateFlow<SearchState?> = combine(data.messages.searches(query, tenantId, memberId), source.filterNotNull(), ::searchState)
        .flowOn(Dispatchers.Default)
        .whileShown(null)

    fun refresh() {
        if (pulling.value) return
        pulling.value = true
        viewModelScope.launch {
            try {
                ignoringNetworkErrors { sync.refreshChats() }
            } finally {
                pulling.value = false
            }
        }
    }

    private fun chats(): Flow<List<Chat>> = data.chats.changes()
        .map { data.chats.chats(tenantId).filter { memberId in it.participants } }

    private fun members(): Flow<Map<String, AppUser>> = data.members.changes()
        .map { data.members.members(tenantId).associate { it.user.id to it.user } }
        .distinctUntilChanged()

    private fun days(): Flow<LocalDate> = flow {
        while (true) {
            val now = ZonedDateTime.now()
            emit(now.toLocalDate())
            val tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
            delay(Duration.between(now, tomorrow).toMillis() + 1)
        }
    }

    private fun searchState(step: SearchStep, source: Source): SearchState? = when (step) {
        SearchStep.Idle -> null
        SearchStep.Loading -> SearchState.Loading
        SearchStep.Failed -> SearchState.Failed
        is SearchStep.Found -> {
            val chats = source.chats.associateBy { it.id }
            SearchState.Found(
                step.query,
                step.results.map { searchRow(it, chats[it.message.chatId], memberId, source.members, source.today) },
            )
        }
    }

    private fun <T> Flow<T>.whileShown(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_DELAY), initial)
}
