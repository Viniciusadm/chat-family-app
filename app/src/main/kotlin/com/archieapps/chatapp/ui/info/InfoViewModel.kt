package com.archieapps.chatapp.ui.info

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.conversation.ConversationSource
import com.archieapps.chatapp.ui.conversation.ConversationTools
import com.archieapps.chatapp.ui.conversation.PhotoDesk
import com.archieapps.chatapp.ui.conversation.awaitRemoval
import com.archieapps.chatapp.ui.conversation.conversationSource
import com.archieapps.chatapp.ui.conversation.nextHeaderChange
import com.archieapps.chatapp.ui.conversation.refreshing
import com.archieapps.chatapp.ui.conversation.signedInUser
import com.archieapps.chatapp.ui.conversation.whileShown
import com.archieapps.chatapp.ui.home.SearchState
import com.archieapps.chatapp.ui.home.SearchStep
import com.archieapps.chatapp.ui.home.searchRow
import com.archieapps.chatapp.ui.home.searches
import com.archieapps.chatapp.ui.management.GroupEditor
import com.archieapps.chatapp.ui.management.GroupTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform

private const val STORAGE_DELAY = 1_000L

class InfoViewModel(
    private val chatId: String,
    container: AppContainer,
    private val messenger: Messenger,
    private val tools: ConversationTools,
    processor: ImageProcessor,
) : ViewModel() {
    private class Input(val source: ConversationSource, val chats: List<Chat>)

    private val data = container.data
    private val online = container.online
    private val user = container.signedInUser()

    private val source: StateFlow<ConversationSource?> =
        container.conversationSource(chatId, user).whileShown(viewModelScope, null)

    val memberId: String = user.id
    val query = TextFieldState()
    val groups = GroupEditor(container.administration, processor, messenger, viewModelScope, container.scope)
    val photos = PhotoDesk(chatId, user, container, messenger, viewModelScope, source.filterNotNull())

    val state: StateFlow<InfoState?> = combine(
        source.filterNotNull(),
        data.chats.changes().map { data.chats.chats(user.tenantId) }.distinctUntilChanged(),
        ::Input,
    ).refreshing({ input, now -> nextHeaderChange(input.source, now) }) { input, now -> infoState(input.source, input.chats, now) }
        .filterNotNull()
        .flowOn(Dispatchers.Default)
        .whileShown(viewModelScope, null)

    val storage: StateFlow<Long?> = data.messages.changes(chatId).conflate().transform<Unit, Long?> {
        emit(data.media.chatSize(chatId))
        delay(STORAGE_DELAY)
    }.flowOn(Dispatchers.IO).whileShown(viewModelScope, null)

    val exporting: StateFlow<Boolean> = tools.exportingChat.map { it == chatId }.whileShown(viewModelScope, false)

    val search: StateFlow<SearchState?> = combine(
        data.messages.searches(query, user.tenantId, user.id, chatId),
        source.filterNotNull(),
        ::searchState,
    ).flowOn(Dispatchers.Default).whileShown(viewModelScope, null)

    fun export() = tools.export(chatId)

    fun clear() = tools.clear(chatId)

    fun editGroup(target: GroupTarget) = whenOnline("Conecte-se à internet para editar o grupo.") { groups.open(target) }

    fun askGroupRemoval() = whenOnline("Conecte-se à internet para apagar o grupo.") { groups.askRemoval(chatId) }

    suspend fun awaitRemoval() = source.filterNotNull().awaitRemoval()

    override fun onCleared() = groups.discardPhoto()

    private fun whenOnline(warning: String, action: () -> Unit) =
        if (online.value) action() else messenger.alert("Sem conexão", warning)

    private fun searchState(step: SearchStep, source: ConversationSource): SearchState? = when (step) {
        SearchStep.Idle -> null
        SearchStep.Loading -> SearchState.Loading
        SearchStep.Failed -> SearchState.Failed
        is SearchStep.Found -> {
            val today = System.currentTimeMillis().toLocalTime().toLocalDate()
            SearchState.Found(step.query, step.results.map { searchRow(it, source.chat, user.id, source.members, today) })
        }
    }
}
