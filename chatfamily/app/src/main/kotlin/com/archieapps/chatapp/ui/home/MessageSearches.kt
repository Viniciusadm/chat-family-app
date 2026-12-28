package com.archieapps.chatapp.ui.home

import android.database.sqlite.SQLiteException
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import com.archieapps.chatapp.data.messages.MessageRepository
import com.archieapps.chatapp.data.messages.SearchResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

const val MIN_SEARCH_CHARS = 2

private const val SEARCH_DELAY = 200L
private const val SEARCH_RELOAD_DELAY = 1_000L

sealed interface SearchStep {
    data object Idle : SearchStep
    data object Loading : SearchStep
    data object Failed : SearchStep
    data class Found(val query: String, val results: List<SearchResult>) : SearchStep
}

@OptIn(ExperimentalCoroutinesApi::class)
fun MessageRepository.searches(
    query: TextFieldState,
    tenantId: String,
    memberId: String,
    chatId: String? = null,
): Flow<SearchStep> {
    var found = false
    return snapshotFlow { query.text.toString().trim() }.distinctUntilChanged().transformLatest { text ->
        if (text.length < MIN_SEARCH_CHARS) {
            found = false
            emit(SearchStep.Idle)
            return@transformLatest
        }
        if (!found) emit(SearchStep.Loading)
        delay(SEARCH_DELAY)
        (if (chatId == null) allChanges() else changes(chatId)).conflate().collect {
            try {
                emit(SearchStep.Found(text, search(tenantId, memberId, text, chatId)))
                found = true
            } catch (_: SQLiteException) {
                found = false
                emit(SearchStep.Failed)
            }
            delay(SEARCH_RELOAD_DELAY)
        }
    }
}
