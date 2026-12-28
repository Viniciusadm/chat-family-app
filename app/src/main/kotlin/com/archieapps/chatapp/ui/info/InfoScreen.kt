package com.archieapps.chatapp.ui.info

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.EnlargedPhoto
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.conversation.DeskViewer
import com.archieapps.chatapp.ui.conversation.awaitRemoval
import com.archieapps.chatapp.ui.home.MIN_SEARCH_CHARS
import com.archieapps.chatapp.ui.home.SearchBar
import com.archieapps.chatapp.ui.home.SearchRow
import com.archieapps.chatapp.ui.home.SearchState
import com.archieapps.chatapp.ui.management.GroupDialogs
import com.archieapps.chatapp.ui.mute.MuteChildSheet
import com.archieapps.chatapp.ui.mute.MuteControl
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val barStyle = textStyle(20, FontWeight.Bold)
private val nameStyle = textStyle(28, FontWeight.Bold, lineHeight = 34, align = TextAlign.Center)
private val subtitleStyle = textStyle(16, align = TextAlign.Center)
private val actionStyle = textStyle(13, FontWeight.SemiBold, align = TextAlign.Center)
private val hintStyle = textStyle(16, lineHeight = 22, align = TextAlign.Center)
private val pillShape = RoundedCornerShape(20.dp)

enum class InfoStart { MEMBERS, MEDIA, SEARCH }

@Composable
fun InfoScreen(
    viewModel: InfoViewModel,
    start: InfoStart,
    mute: MuteControl,
    onMember: (memberId: String) -> Unit,
    onChat: (chatId: String) -> Unit,
    onMessage: (messageId: String) -> Unit,
    onRemoved: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val exporting by viewModel.exporting.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(if (start == InfoStart.MEDIA) InfoTab.MEDIA else InfoTab.MEMBERS) }
    var searching by rememberSaveable { mutableStateOf(start == InfoStart.SEARCH) }
    var openedPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var enlarged by rememberSaveable { mutableStateOf(false) }
    var muteOpen by rememberSaveable { mutableStateOf(false) }
    val leave by rememberUpdatedState(onRemoved)
    LaunchedEffect(viewModel) {
        viewModel.awaitRemoval()
        leave()
    }
    val closeSearch = {
        searching = false
        viewModel.query.clearText()
    }
    BackHandler(searching, closeSearch)
    val groups = viewModel.groups
    val shown = state
    val showPhoto = enlarged && shown?.photoUrl != null
    val covered = showPhoto || muteOpen || openedPhoto != null || groups.form != null || groups.removal != null || groups.chosenPhoto != null
    Box(Modifier.behindOverlay(covered)) {
        Screen {
            TopBar(searching, if (searching) closeSearch else onBack)
            when {
                shown == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingDots() }
                searching -> SearchPanel(viewModel, shown.name, onMessage)
                else -> InfoTabs(viewModel, shown, tab, exporting, { tab = it }, onMember, onChat, { openedPhoto = it }) {
                    Hero(shown) { enlarged = true }
                    Actions(
                        state = shown,
                        onSearch = { searching = true },
                        onExport = viewModel::export,
                        onMute = { muteOpen = true },
                        onEdit = { shown.group?.let(viewModel::editGroup) },
                    )
                }
            }
        }
    }
    val closeTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp
    EnlargedPhoto(shown?.photoUrl, showPhoto, closeTop, Modifier.fillMaxWidth().fillMaxHeight(0.8f)) { enlarged = false }
    DeskViewer(
        desk = viewModel.photos,
        openedId = openedPhoto,
        readOnly = shown?.closed == true,
        canReply = shown?.canReply != false,
        onShowInChat = onMessage,
        onClose = { openedPhoto = null },
    )
    if (shown == null) return
    shown.child?.let { MuteChildSheet(muteOpen, it.id, it.name, viewModel.memberId, mute, onClose = { muteOpen = false }) }
    if (shown.group != null) GroupDialogs(groups, shown.people) { shown.photoUrl }
}

@Composable
private fun TopBar(searching: Boolean, onBack: () -> Unit) {
    val colors = Theme.colors
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(WindowInsets.statusBars.asPaddingValues())
            .padding(start = 8.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Pressable(
            onClick = onBack,
            modifier = Modifier.size(44.dp),
            decoration = Modifier.background(if (pressed) colors.muted else Color.Transparent, CircleShape),
            label = if (searching) "Fechar busca" else "Voltar",
            pressedAlpha = 1f,
            interactions = interactions,
        ) {
            Icon(R.drawable.ic_arrow_back, 24.dp, colors.foreground)
        }
        if (searching) Label("Pesquisar", barStyle, colors.foreground, Modifier.weight(1f).semantics { heading() }, maxLines = 1)
    }
}

@Composable
private fun Hero(state: InfoState, onPhoto: () -> Unit) {
    val colors = Theme.colors
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, top = 8.dp, end = 24.dp, bottom = 24.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterHorizontally,
    ) {
        Pressable(
            onClick = onPhoto,
            modifier = Modifier.padding(bottom = 12.dp),
            enabled = state.photoUrl != null,
            label = if (state.photoUrl == null) "Foto de ${state.name}" else "Ver foto de ${state.name}",
            role = if (state.photoUrl == null) Role.Image else Role.Button,
            pressedAlpha = 0.85f,
            disabledAlpha = 1f,
        ) {
            Avatar(
                state.avatarName,
                state.photoUrl,
                128.dp,
                if (state.isGroup) R.drawable.ic_people_outline else R.drawable.ic_person_outline,
            )
        }
        Label(state.name, nameStyle, colors.foreground, Modifier.semantics { heading() })
        Label(state.subtitle, subtitleStyle, colors.mutedForeground)
    }
}

@Composable
private fun Actions(state: InfoState, onSearch: () -> Unit, onExport: () -> Unit, onMute: () -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        val each = Modifier.weight(1f, fill = false).widthIn(max = 96.dp)
        Action(R.drawable.ic_search, "Pesquisar", "Pesquisar mensagens nesta conversa", each, onClick = onSearch)
        Action(R.drawable.ic_share_social_outline, "Exportar", "Exportar conversa", each, onClick = onExport)
        if (state.child != null) {
            val icon = if (state.childMuted) R.drawable.ic_volume_mute else R.drawable.ic_volume_mute_outline
            Action(icon, "Silenciar", "Silenciar ${state.name}", each, state.childMuted, onMute)
        }
        if (state.group != null) Action(R.drawable.ic_create_outline, "Editar", "Editar grupo", each, onClick = onEdit)
    }
}

@Composable
private fun Action(icon: Int, text: String, label: String, modifier: Modifier, active: Boolean = false, onClick: () -> Unit) {
    val colors = Theme.colors
    Pressable(onClick, modifier, label = label, pressedAlpha = 0.7f) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Box(
                Modifier.fillMaxWidth().height(56.dp).background(if (active) colors.primaryTintStrong else colors.card, pillShape),
                Alignment.Center,
            ) {
                Icon(icon, 24.dp, colors.primary)
            }
            CompactFontScale { Label(text, actionStyle, colors.foreground, maxLines = 1) }
        }
    }
}

@Composable
private fun SearchPanel(viewModel: InfoViewModel, chatName: String, onMessage: (messageId: String) -> Unit) {
    val state by viewModel.search.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SearchBar(viewModel.query, "Buscar em $chatName", focus)
    val typed = viewModel.query.text.trim().length >= MIN_SEARCH_CHARS
    when (val found = state.takeIf { typed } ?: if (typed) SearchState.Loading else null) {
        null -> Centered { Hint("Digite pelo menos 2 letras para buscar nas mensagens desta conversa.") }
        SearchState.Loading -> Centered { Spinner(Theme.colors.primary) }
        SearchState.Failed -> Centered { Hint("Não foi possível buscar. Tente novamente em alguns instantes.") }
        is SearchState.Found -> if (found.rows.isEmpty()) {
            Centered { Hint("Nenhuma mensagem encontrada.") }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(found.rows, key = { it.messageId }) { row -> SearchRow(row) { onMessage(row.messageId) } }
            }
        }
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterHorizontally,
) { content() }

@Composable
fun Hint(text: String) = Label(text, hintStyle, Theme.colors.mutedForeground)
