package com.archieapps.chatapp.ui.management

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.AppHeader
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.ButtonKind
import com.archieapps.chatapp.ui.components.CardGroup
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.GroupRow
import com.archieapps.chatapp.ui.components.HeaderAction
import com.archieapps.chatapp.ui.components.HeaderIcon
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.RowIcon
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.SectionTitle
import com.archieapps.chatapp.ui.components.Segments
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.mute.MuteChildSheet
import com.archieapps.chatapp.ui.mute.MuteControl
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.launch

private val nameStyle = textStyle(16, FontWeight.SemiBold, lineHeight = 22)
private val metaStyle = textStyle(14, lineHeight = 19)
private val mutedStyle = textStyle(14, FontWeight.SemiBold, lineHeight = 19)
private val codeStyle = textStyle(14, FontWeight.Medium, letterSpacing = 1.sp).copy(fontFamily = FontFamily.Monospace)
private val errorStyle = textStyle(15, FontWeight.SemiBold)

@Composable
fun ManagementScreen(viewModel: ManagementViewModel, mute: MuteControl, onEncryption: () -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var muting by remember { mutableStateOf<MemberCard?>(null) }
    var muteOpen by remember { mutableStateOf(false) }
    val groups = viewModel.groups
    val covered = muteOpen || viewModel.memberForm != null || viewModel.childRemoval != null ||
        groups.form != null || groups.removal != null || groups.chosenPhoto != null
    Box(Modifier.behindOverlay(covered)) {
        Screen {
            AppHeader("Gerenciamento", onBack, listOf(HeaderAction("Sair", viewModel::logout) { HeaderIcon(R.drawable.ic_log_out_outline) }))
            when (val shown = state) {
                null -> Loading()
                else -> Sections(viewModel, shown, onEncryption) {
                    muting = it
                    muteOpen = true
                }
            }
        }
    }
    AddMemberDialog(viewModel)
    ChildRemovalDialog(viewModel)
    GroupDialogs(groups, state?.people.orEmpty()) { chatId -> state?.chats?.firstOrNull { it.chatId == chatId }?.photoUrl }
    muting?.let {
        MuteChildSheet(muteOpen, it.id, it.name, viewModel.adultId, mute, onClose = { muteOpen = false })
    }
}

@Composable
private fun Loading() = Column(
    Modifier.fillMaxSize(),
    Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    LoadingDots()
}

@Composable
private fun Sections(viewModel: ManagementViewModel, state: ManagementState, onEncryption: () -> Unit, onMute: (MemberCard) -> Unit) {
    val online by viewModel.online.collectAsStateWithLifecycle()
    val answering by viewModel.answeringDevice.collectAsStateWithLifecycle()
    val groups = viewModel.groups
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (state.devices.isNotEmpty()) {
            item(key = "devices") {
                Section("Esperando sua aprovação") {
                    for (card in state.devices) key(card.device.id) { DeviceItem(card, online, !answering, viewModel::approve, viewModel::refuse) }
                }
            }
        }
        item(key = "members") {
            Section("Família") {
                for (member in state.members) {
                    key(member.id) { MemberItem(member, online, viewModel::codeCopied, { onMute(member) }) { viewModel.askChildRemoval(member) } }
                }
                if (online) GroupRow("Adicionar participante", onClick = viewModel::openMemberForm) { AddIcon(R.drawable.ic_person_add) }
            }
        }
        item(key = "chats") {
            Section("Conversas") {
                for (chat in state.chats) key(chat.chatId) { ChatItem(chat, online, groups::open) { groups.askRemoval(chat.chatId) } }
                if (online) GroupRow("Criar grupo", onClick = { groups.open(null) }) { AddIcon(R.drawable.ic_add) }
            }
        }
        item(key = "security") {
            Section("Segurança") {
                GroupRow(
                    "Senha de criptografia",
                    subtitle = "Protege o backup das conversas",
                    onClick = onEncryption,
                    trailing = { Icon(R.drawable.ic_chevron_forward, 20.dp, Theme.colors.mutedForeground) },
                ) { RowIcon(R.drawable.ic_lock_closed_outline) }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column {
    SectionTitle(title)
    CardGroup(content = content)
}

@Composable
fun AddIcon(icon: Int) = Box(Modifier.size(44.dp).background(Theme.colors.action, CircleShape), Alignment.Center) {
    Icon(icon, 22.dp, Theme.colors.actionForeground)
}

@Composable
private fun CardAction(icon: Int, label: String, color: Color, onClick: () -> Unit) =
    Pressable(onClick, Modifier.size(40.dp), label = label) { Icon(icon, 22.dp, color) }

@Composable
private fun MemberItem(member: MemberCard, online: Boolean, onCopied: () -> Unit, onMute: () -> Unit, onDelete: () -> Unit) {
    val colors = Theme.colors
    val adult = member.role == UserRole.ADULT
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Avatar(member.name, member.photoUrl, 44.dp)
        Column(Modifier.weight(1f)) {
            Label(member.name, nameStyle, colors.foreground)
            Label(if (!adult) "Criança" else if (member.code == null) "Adulto" else "Adulto, convite pendente", metaStyle, colors.mutedForeground)
            if (member.muted != null) Label(member.muted, mutedStyle, colors.destructive)
            if (member.code != null) LoginCode(member.code, member.name, adult, onCopied)
        }
        if (!adult && online) {
            Row {
                CardAction(
                    icon = if (member.muted == null) R.drawable.ic_volume_mute_outline else R.drawable.ic_volume_mute,
                    label = "Silenciar ${member.name}",
                    color = if (member.muted == null) colors.foreground else colors.destructive,
                    onClick = onMute,
                )
                CardAction(R.drawable.ic_trash_outline, "Apagar ${member.name}", colors.destructive, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun LoginCode(code: String, name: String, invite: Boolean, onCopied: () -> Unit) {
    val colors = Theme.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Pressable(
        onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipData.newPlainText(null, code).toClipEntry())
                onCopied()
            }
        },
        modifier = Modifier.padding(top = 6.dp),
        decoration = Modifier.background(colors.muted, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        label = if (invite) "Copiar código de convite de $name" else "Copiar código de acesso de $name",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(code, codeStyle, colors.foreground, Modifier.weight(1f, fill = false))
            Icon(R.drawable.ic_copy_outline, 16.dp, colors.primary)
        }
    }
}

@Composable
private fun DeviceItem(
    card: DeviceCard,
    online: Boolean,
    enabled: Boolean,
    onApprove: (PendingDevice) -> Unit,
    onRefuse: (PendingDevice) -> Unit,
) {
    val owner = card.device.ownerName
    Column {
        GroupRow(owner, subtitle = "Aparelho ${card.detail}") { Avatar(owner, null, 44.dp) }
        if (online) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    "Recusar",
                    { onRefuse(card.device) },
                    Modifier.weight(1f),
                    kind = ButtonKind.DANGER,
                    enabled = enabled,
                    label = "Recusar dispositivo de $owner",
                )
                ActionButton("Aprovar", { onApprove(card.device) }, Modifier.weight(1f), enabled = enabled, label = "Aprovar dispositivo de $owner")
            }
        }
    }
}

@Composable
private fun ChatItem(chat: ChatCard, online: Boolean, onEdit: (GroupTarget) -> Unit, onDelete: () -> Unit) {
    val colors = Theme.colors
    val group = chat.group
    GroupRow(
        title = chat.name,
        subtitle = if (group == null) "Conversa particular" else "${chat.size} membros",
        trailing = {
            if (online && group != null) {
                Row {
                    CardAction(R.drawable.ic_pencil_outline, "Editar conversa ${chat.name}", colors.primary) { onEdit(group) }
                    CardAction(R.drawable.ic_trash_outline, "Apagar conversa ${chat.name}", colors.destructive, onClick = onDelete)
                }
            }
        },
    ) {
        Avatar(chat.name, chat.photoUrl, 44.dp, if (group == null) R.drawable.ic_chatbubble_outline else R.drawable.ic_people_outline)
    }
}

@Composable
private fun AddMemberDialog(viewModel: ManagementViewModel) = FormDialog(
    form = viewModel.memberForm,
    title = { "Adicionar participante" },
    busy = { it.saving },
    onClose = viewModel::closeMemberForm,
    action = { form ->
        FormAction(if (form.saving) "Criando..." else "Criar", enabled = !form.saving && form.name.text.isNotBlank()) {
            viewModel.addMember(form)
        }
    },
) { form ->
    val colors = Theme.colors
    Field(
        state = form.name,
        placeholder = "Nome",
        kind = FieldKind.NAME,
        modifier = Modifier.padding(bottom = 12.dp),
        enabled = !form.saving,
        autofill = false,
    )
    Label("Quem é?", formLabelStyle, colors.mutedForeground, Modifier.padding(bottom = 8.dp))
    Segments(
        options = listOf(UserRole.CHILD, UserRole.ADULT),
        chosen = form.role,
        text = { if (it == UserRole.CHILD) "Criança" else "Adulto" },
        role = Role.RadioButton,
        modifier = Modifier.padding(bottom = 4.dp),
        enabled = !form.saving,
    ) { form.role = it }
    form.error?.let { Label(it, errorStyle, colors.destructive, Modifier.padding(top = 8.dp)) }
}

@Composable
private fun ChildRemovalDialog(viewModel: ManagementViewModel) = FormDialog(
    form = viewModel.childRemoval,
    title = { "Apagar criança?" },
    busy = { it.busy },
    onClose = viewModel::closeChildRemoval,
    action = { target -> deletion(target.busy) { viewModel.removeChild(target) } },
) { target ->
    FormDescription(
        "Tem certeza que deseja apagar ${target.name}? Esta ação não pode ser desfeita e a criança será " +
            "deslogada dos dispositivos já conectados.",
    )
    CheckRow("Apagar também as mensagens", target.withChats, !target.busy) { target.withChats = !target.withChats }
}
