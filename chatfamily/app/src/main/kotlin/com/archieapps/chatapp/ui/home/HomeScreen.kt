package com.archieapps.chatapp.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.ui.components.AppHeader
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.HeaderAction
import com.archieapps.chatapp.ui.components.HeaderIcon
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.PullToRefresh
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val emptyTitleStyle = textStyle(20, FontWeight.SemiBold, align = TextAlign.Center)
private val noticeTitleStyle = textStyle(16, FontWeight.SemiBold, align = TextAlign.Center)
private val noticeStyle = textStyle(14, lineHeight = 20, align = TextAlign.Center)
private val listPadding = PaddingValues(bottom = 24.dp)

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onProfile: () -> Unit,
    onManagement: () -> Unit,
    onChat: (chatId: String, messageId: String?) -> Unit,
) {
    val user by viewModel.user.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val searching = viewModel.query.text.trim().length >= MIN_SEARCH_CHARS
    Screen {
        AppHeader(
            title = "Conversas",
            actions = buildList {
                add(HeaderAction("Perfil", onProfile) { Avatar(user.name, user.photoUrl, 30.dp) })
                if (user.role == UserRole.ADULT) {
                    add(HeaderAction("Gerenciamento", onManagement) { HeaderIcon(R.drawable.ic_settings_outline) })
                }
            },
        )
        SearchBar(viewModel.query)
        val loaded = rows
        when {
            searching -> SearchResults(search ?: SearchState.Loading, onChat)
            loaded == null -> Loading("Carregando conversas", large = true)
            else -> {
                val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
                PullToRefresh(refreshing, viewModel::refresh) {
                    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = listPadding) {
                        if (loaded.isEmpty()) item { NoChats(Modifier.fillParentMaxSize()) }
                        items(loaded, key = { it.chatId }) { row -> ChatRow(row) { onChat(row.chatId, null) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(state: SearchState, onChat: (chatId: String, messageId: String?) -> Unit) {
    when (state) {
        SearchState.Loading -> Loading("Buscando", large = false)
        SearchState.Failed -> Notice("Não foi possível buscar", "Tente novamente em alguns instantes.")
        is SearchState.Found -> if (state.rows.isEmpty()) {
            Notice("Nenhum resultado", "Não encontramos mensagens com “${state.query}”.")
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
                items(state.rows, key = { it.messageId }) { row -> SearchRow(row) { onChat(row.chatId, row.messageId) } }
            }
        }
    }
}

@Composable
private fun Loading(description: String, large: Boolean) {
    Box(
        modifier = Modifier.fillMaxSize().semantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        },
        contentAlignment = Alignment.Center,
    ) {
        Spinner(Theme.colors.primary, large = large)
    }
}

@Composable
private fun Notice(title: String, message: String) {
    val colors = Theme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 32.dp, top = 48.dp, end = 32.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Label(title, noticeTitleStyle, colors.foreground)
        Label(message, noticeStyle, colors.mutedForeground, Modifier.padding(top = 4.dp).widthIn(max = 280.dp))
    }
}

@Composable
private fun NoChats(modifier: Modifier) {
    val colors = Theme.colors
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = 24.dp)
                .size(96.dp)
                .background(colors.primaryTintStrong, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(R.drawable.ic_chatbubbles_outline, 44.dp, colors.primary)
        }
        Label("Nenhuma conversa por aqui", emptyTitleStyle, colors.foreground)
        Label(
            "Quando alguém iniciar um chat, ele aparecerá nesta lista.",
            noticeStyle,
            colors.mutedForeground,
            Modifier.padding(top = 12.dp).widthIn(max = 280.dp),
        )
    }
}
