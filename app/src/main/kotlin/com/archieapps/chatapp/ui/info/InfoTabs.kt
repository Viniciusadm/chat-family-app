package com.archieapps.chatapp.ui.info

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.CardGroup
import com.archieapps.chatapp.ui.components.GroupRow
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LocalPhoto
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.RowIcon
import com.archieapps.chatapp.ui.components.SectionTitle
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.bottomHairline
import com.archieapps.chatapp.ui.management.AddIcon
import com.archieapps.chatapp.ui.photo.ViewerPhoto
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private const val COLUMNS = 3

private val tabStyle = textStyle(16, FontWeight.Medium)
private val selectedTabStyle = textStyle(16, FontWeight.Bold)
private val tileShape = RoundedCornerShape(12.dp)

enum class InfoTab { MEMBERS, MEDIA, SETTINGS }

@Composable
fun InfoTabs(
    viewModel: InfoViewModel,
    state: InfoState,
    tab: InfoTab,
    exporting: Boolean,
    onTab: (InfoTab) -> Unit,
    onMember: (memberId: String) -> Unit,
    onChat: (chatId: String) -> Unit,
    onPhoto: (messageId: String) -> Unit,
    top: @Composable () -> Unit,
) {
    val photos = if (tab == InfoTab.MEDIA) viewModel.photos.all.collectAsStateWithLifecycle().value else null
    val storage = if (tab == InfoTab.SETTINGS) viewModel.storage.collectAsStateWithLifecycle().value else null
    val rows = remember(photos) { photos?.asReversed()?.chunked(COLUMNS) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "top") { Column { top() } }
        stickyHeader(key = "tabs") { TabBar(state.isGroup, tab, onTab) }
        when (tab) {
            InfoTab.MEMBERS -> if (state.isGroup) members(viewModel, state, onMember) else commonGroups(state.commonGroups, onChat)
            InfoTab.MEDIA -> media(rows, viewModel.photos::load, onPhoto)
            InfoTab.SETTINGS -> item(key = "settings") { Settings(viewModel, state, storage, exporting) }
        }
    }
}

@Composable
private fun TabBar(isGroup: Boolean, selected: InfoTab, onSelect: (InfoTab) -> Unit) {
    val colors = Theme.colors
    val position = remember { Animatable(selected.ordinal.toFloat()) }
    LaunchedEffect(selected) { position.animateTo(selected.ordinal.toFloat(), spring(dampingRatio = 0.674f, stiffness = 220f)) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.background)
            .bottomHairline(colors.border)
            .drawWithContent {
                drawContent()
                val inset = 20.dp.toPx()
                val height = 3.dp.toPx()
                val width = size.width / InfoTab.entries.size
                clipRect {
                    drawRoundRect(
                        color = colors.primary,
                        topLeft = Offset(position.value * width + inset, size.height - height),
                        size = Size(width - inset * 2, height * 2),
                        cornerRadius = CornerRadius(height),
                    )
                }
            }
            .selectableGroup(),
    ) {
        for (tab in InfoTab.entries) {
            val chosen = tab == selected
            Pressable(
                onClick = { onSelect(tab) },
                modifier = Modifier.weight(1f),
                decoration = Modifier.semantics { this.selected = chosen },
                role = Role.Tab,
                pressedAlpha = 1f,
            ) {
                CompactFontScale {
                    Label(
                        text = when (tab) {
                            InfoTab.MEMBERS -> if (isGroup) "Membros" else "Em comum"
                            InfoTab.MEDIA -> "Mídias"
                            InfoTab.SETTINGS -> "Ajustes"
                        },
                        style = if (chosen) selectedTabStyle else tabStyle,
                        color = if (chosen) colors.foreground else colors.mutedForeground,
                        modifier = Modifier.padding(vertical = 16.dp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) = SectionTitle(text, Modifier.padding(start = 16.dp, top = 20.dp, end = 16.dp))

private fun LazyListScope.members(viewModel: InfoViewModel, state: InfoState, onMember: (memberId: String) -> Unit) {
    item(key = "count") { Section(if (state.members.size == 1) "1 membro" else "${state.members.size} membros") }
    if (state.group != null) {
        item(key = "add") {
            GroupRow("Adicionar membros", onClick = { viewModel.editGroup(state.group) }) { AddIcon(R.drawable.ic_person_add) }
        }
    }
    items(state.members, key = { it.id }) { member ->
        GroupRow(
            title = member.title,
            subtitle = member.muted ?: member.role?.let { if (it == UserRole.ADULT) "Adulto" else "Criança" },
            label = listOfNotNull("Ver perfil de ${member.title}", member.muted).joinToString(", "),
            onClick = if (member.self) null else ({ onMember(member.id) }),
        ) {
            Avatar(member.name, member.photoUrl, 44.dp)
        }
    }
}

private fun LazyListScope.commonGroups(groups: List<InfoGroup>, onChat: (chatId: String) -> Unit) {
    item(key = "count") {
        Section(
            when (groups.size) {
                0 -> "Grupos em comum"
                1 -> "1 grupo em comum"
                else -> "${groups.size} grupos em comum"
            },
        )
    }
    if (groups.isEmpty()) {
        item(key = "empty") { Box(Modifier.fillMaxWidth().padding(20.dp, 24.dp), Alignment.Center) { Hint("Vocês ainda não estão em nenhum grupo juntos.") } }
    }
    items(groups, key = { it.chatId }) { group ->
        GroupRow(group.name, subtitle = "${group.size} membros", onClick = { onChat(group.chatId) }) {
            Avatar(group.name, group.photoUrl, 44.dp, R.drawable.ic_people_outline)
        }
    }
}

private fun LazyListScope.media(rows: List<List<ViewerPhoto>>?, onLoad: (messageId: String) -> Unit, onPhoto: (messageId: String) -> Unit) {
    if (rows == null) {
        item(key = "loading") { Centered { Spinner(Theme.colors.primary) } }
        return
    }
    if (rows.isEmpty()) {
        item(key = "empty") {
            Centered {
                Icon(R.drawable.ic_images_outline, 40.dp, Theme.colors.mutedForeground)
                Hint("Nenhuma foto nesta conversa ainda.")
            }
        }
        return
    }
    items(rows, key = { it.first().messageId }) { photos ->
        Row(Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp), Arrangement.spacedBy(6.dp)) {
            for (photo in photos) Tile(photo, Modifier.weight(1f), onLoad) { onPhoto(photo.messageId) }
            if (photos.size < COLUMNS) repeat(COLUMNS - photos.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Tile(photo: ViewerPhoto, modifier: Modifier, onLoad: (messageId: String) -> Unit, onClick: () -> Unit) {
    val colors = Theme.colors
    Pressable(
        onClick = onClick,
        modifier = modifier.aspectRatio(1f),
        decoration = Modifier.clip(tileShape).background(colors.muted),
        label = "Abrir foto",
        pressedAlpha = 0.8f,
    ) {
        if (photo.path == null) {
            LaunchedEffect(photo.messageId) { onLoad(photo.messageId) }
        } else {
            LocalPhoto(photo.path, Modifier.fillMaxSize(), crossfadeMillis = 120)
        }
    }
}

@Composable
private fun Settings(viewModel: InfoViewModel, state: InfoState, storage: Long?, exporting: Boolean) =
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp)) {
        CardGroup {
            GroupRow(
                "Armazenamento",
                subtitle = if (storage == null) "Calculando…" else "${formatBytes(storage)} em fotos e áudios neste aparelho",
            ) { RowIcon(R.drawable.ic_folder_open_outline) }
            GroupRow("Criptografia de ponta a ponta", subtitle = "Só quem participa da conversa consegue ler as mensagens.") {
                RowIcon(R.drawable.ic_lock_closed_outline)
            }
            GroupRow(
                if (exporting) "Exportando…" else "Exportar conversa",
                subtitle = "Gera um arquivo de texto com as mensagens",
                onClick = if (exporting) null else viewModel::export,
            ) { RowIcon(R.drawable.ic_share_outline) }
        }
        CardGroup {
            GroupRow(
                "Limpar conversa",
                subtitle = "Apaga as mensagens só deste aparelho",
                destructive = true,
                onClick = viewModel::clear,
            ) { RowIcon(R.drawable.ic_remove_circle_outline, destructive = true) }
            if (state.group != null) {
                GroupRow(
                    "Apagar grupo",
                    subtitle = "Remove o grupo e as mensagens para todos",
                    destructive = true,
                    onClick = viewModel::askGroupRemoval,
                ) { RowIcon(R.drawable.ic_trash_outline, destructive = true) }
            }
        }
    }
