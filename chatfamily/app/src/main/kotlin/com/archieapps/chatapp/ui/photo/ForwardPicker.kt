package com.archieapps.chatapp.ui.photo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.bottomHairline
import com.archieapps.chatapp.ui.home.ChatRowState
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val titleStyle = textStyle(16, FontWeight.SemiBold)
private val nameStyle = textStyle(16)
private val emptyStyle = textStyle(14, align = TextAlign.Center)

@Composable
fun ForwardPicker(chats: List<ChatRowState>?, onSelect: (chatId: String) -> Unit, onClose: () -> Unit) {
    val colors = Theme.colors
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(colors.background).pointerInput(Unit) {}) {
        Row(
            modifier = Modifier.fillMaxWidth().bottomHairline(colors.headerBorder).statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pressable(onClose, Modifier.size(44.dp), label = "Cancelar encaminhamento", pressedAlpha = 0.7f) {
                Icon(R.drawable.ic_arrow_back, 24.dp, colors.foreground)
            }
            CompactFontScale { Label("Encaminhar para…", titleStyle, colors.foreground, Modifier.weight(1f).semantics { heading() }, maxLines = 1) }
        }
        when {
            chats == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(colors.primary) }
            chats.isEmpty() -> Label(
                "Nenhuma conversa disponível.",
                emptyStyle,
                colors.mutedForeground,
                Modifier.fillMaxWidth().padding(20.dp),
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                items(chats, key = { it.chatId }) { ForwardRow(it) { onSelect(it.chatId) } }
            }
        }
    }
}

@Composable
private fun ForwardRow(chat: ChatRowState, onClick: () -> Unit) {
    val colors = Theme.colors
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.muted else Color.Transparent)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Encaminhar para ${chat.name}" }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(chat.avatarName, chat.photoUrl, 44.dp, chat.icon)
        Label(chat.name, nameStyle, colors.foreground, Modifier.weight(1f), maxLines = 1)
    }
}
