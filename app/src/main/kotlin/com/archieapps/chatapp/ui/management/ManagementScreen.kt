package com.archieapps.chatapp.ui.management

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.ui.components.AppHeader
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.HeaderAction
import com.archieapps.chatapp.ui.components.HeaderIcon
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.mute.MuteChildSheet
import com.archieapps.chatapp.ui.mute.MuteControl
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.launch

private val cardShape = RoundedCornerShape(12.dp)
private val badgeShape = RoundedCornerShape(8.dp)
private val sectionStyle = textStyle(12, FontWeight.SemiBold, letterSpacing = 0.5.sp)
private val titleStyle = textStyle(16, FontWeight.SemiBold)
private val metaStyle = textStyle(12)
private val strongMetaStyle = textStyle(12, FontWeight.SemiBold)
private val codeStyle = textStyle(12, letterSpacing = 1.sp).copy(fontFamily = FontFamily.Monospace)
private val emptyStyle = textStyle(14)
private val chipStyle = textStyle(15)
private val chosenChipStyle = textStyle(15, FontWeight.SemiBold)
private val errorStyle = textStyle(14)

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
    Spinner(Theme.colors.primary, large = true)
    LoadingDots()
}

@Composable
private fun Sections(viewModel: ManagementViewModel, state: ManagementState, onEncryption: () -> Unit, onMute: (MemberCard) -> Unit) {
    val online by viewModel.online.collectAsStateWithLifecycle()
    val answering by viewModel.answeringDevice.collectAsStateWithLifecycle()
    val groups = viewModel.groups
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionTitle(R.drawable.ic_people_outline, "Participantes") }
        items(state.members, key = { "m${it.id}" }) { member ->
            MemberItem(member, online, viewModel::codeCopied, { onMute(member) }) { viewModel.askChildRemoval(member) }
        }
        if (online) item { AddButton("Adicionar participante", R.drawable.ic_person_add_outline, viewModel::openMemberForm) }
        item { SectionTitle(R.drawable.ic_phone_portrait_outline, "Dispositivos pendentes") }
        if (state.devices.isEmpty()) item { NoDevices() }
        items(state.devices, key = { "d${it.device.id}" }) { DeviceItem(it, online, !answering, viewModel::approve, viewModel::refuse) }
        item { SectionTitle(R.drawable.ic_chatbubbles_outline, "Conversas") }
        items(state.chats, key = { "c${it.chatId}" }) { chat -> ChatItem(chat, online, groups::open) { groups.askRemoval(chat.chatId) } }
        if (online) item { AddButton("Criar conversa", R.drawable.ic_add_circle_outline) { groups.open(null) } }
        item { SectionTitle(R.drawable.ic_lock_closed_outline, "Segurança") }
        item { SecurityItem(onEncryption) }
    }
}

@Composable
private fun SectionTitle(icon: Int, text: String) = Row(
    Modifier.padding(top = 16.dp, bottom = 8.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    Icon(icon, 16.dp, Theme.colors.primary)
    Label(text.uppercase(), sectionStyle, Theme.colors.mutedForeground, Modifier.semantics { heading() })
}

@Composable
private fun Modifier.card(): Modifier {
    val colors = Theme.colors
    return fillMaxWidth().background(colors.card, cardShape).border(1.dp, colors.border, cardShape).padding(17.dp)
}

@Composable
private fun AddButton(text: String, icon: Int, onClick: () -> Unit) =
    OutlineButton(text, icon, onClick, Modifier.padding(top = 4.dp, bottom = 8.dp).fillMaxWidth())

@Composable
private fun CardAction(icon: Int, label: String, color: Color, size: Int = 22, enabled: Boolean = true, onClick: () -> Unit) =
    Pressable(onClick, enabled = enabled, label = label, pressedAlpha = 1f, disabledAlpha = 0.5f) {
        Icon(icon, size.dp, color, Modifier.padding(8.dp))
    }

@Composable
private fun MemberItem(member: MemberCard, online: Boolean, onCopied: () -> Unit, onMute: () -> Unit, onDelete: () -> Unit) {
    val colors = Theme.colors
    val adult = member.role == UserRole.ADULT
    Row(Modifier.padding(bottom = 8.dp).card(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(member.name, member.photoUrl, 40.dp)
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Label(member.name, titleStyle, colors.foreground, Modifier.weight(1f))
                if (!adult) RoleBadge(member.role)
            }
            if (member.code == null) {
                Label("Conta com e-mail", metaStyle, colors.mutedForeground, Modifier.padding(top = 4.dp))
            } else {
                LoginCode(member.code, member.name, adult, onCopied)
            }
            if (member.muted != null) {
                Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Icon(R.drawable.ic_volume_mute, 14.dp, colors.destructive)
                    Label(member.muted, strongMetaStyle, colors.destructive)
                }
            }
        }
        if (adult) {
            RoleBadge(member.role)
        } else if (online) {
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

@Composable
private fun RoleBadge(role: UserRole) {
    val colors = Theme.colors
    val adult = role == UserRole.ADULT
    CompactFontScale {
        Label(
            if (adult) "Adulto" else "Criança",
            strongMetaStyle,
            if (adult) colors.primaryForeground else colors.foreground,
            Modifier.background(if (adult) colors.primary else colors.muted, badgeShape).padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun LoginCode(code: String, name: String, invite: Boolean, onCopied: () -> Unit) {
    val colors = Theme.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Label(if (invite) "Convite: $code" else code, codeStyle, colors.mutedForeground, Modifier.weight(1f, fill = false))
        Pressable(
            onClick = {
                scope.launch {
                    clipboard.setClipEntry(ClipData.newPlainText(null, code).toClipEntry())
                    onCopied()
                }
            },
            label = if (invite) "Copiar código de convite de $name" else "Copiar código de acesso de $name",
            pressedAlpha = 0.85f,
        ) {
            Icon(R.drawable.ic_copy_outline, 18.dp, colors.mutedForeground)
        }
    }
}

@Composable
private fun NoDevices() {
    val colors = Theme.colors
    Box(Modifier.padding(bottom = 8.dp).fillMaxWidth().background(colors.muted, cardShape).padding(24.dp), Alignment.Center) {
        Label("Nenhum dispositivo pendente", emptyStyle, colors.mutedForeground)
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
    val colors = Theme.colors
    val owner = card.device.ownerName
    Row(Modifier.padding(bottom = 8.dp).card(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        CardText(owner, card.detail, Modifier.weight(1f))
        if (online) {
            CardAction(R.drawable.ic_checkmark_circle, "Aprovar dispositivo de $owner", colors.primary, 28, enabled) { onApprove(card.device) }
            CardAction(R.drawable.ic_close_circle, "Recusar dispositivo de $owner", colors.destructive, 28, enabled) { onRefuse(card.device) }
        }
    }
}

@Composable
private fun CardText(title: String, meta: String, modifier: Modifier) = Column(modifier) {
    Label(title, titleStyle, Theme.colors.foreground)
    Label(meta, metaStyle, Theme.colors.mutedForeground, Modifier.padding(top = 4.dp))
}

@Composable
private fun ChatItem(chat: ChatCard, online: Boolean, onEdit: (GroupTarget) -> Unit, onDelete: () -> Unit) {
    val colors = Theme.colors
    Row(Modifier.padding(bottom = 8.dp).card(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(chat.name, chat.photoUrl, 40.dp, if (chat.group == null) R.drawable.ic_chatbubble_outline else R.drawable.ic_people_outline)
        CardText(chat.name, "${chat.size} membros", Modifier.weight(1f))
        if (online && chat.group != null) {
            CardAction(R.drawable.ic_pencil_outline, "Editar conversa ${chat.name}", colors.primary) { onEdit(chat.group) }
            CardAction(R.drawable.ic_trash_outline, "Apagar conversa ${chat.name}", colors.destructive, onClick = onDelete)
        }
    }
}

@Composable
private fun SecurityItem(onClick: () -> Unit) {
    val colors = Theme.colors
    Pressable(onClick, Modifier.padding(bottom = 8.dp), pressedAlpha = 0.85f) {
        Row(Modifier.card(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(R.drawable.ic_lock_closed_outline, 22.dp, colors.foreground)
            CardText("Senha de criptografia", "Proteger backup das chaves no servidor", Modifier.weight(1f))
            Icon(R.drawable.ic_chevron_forward, 20.dp, colors.mutedForeground)
        }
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
        horizontalPadding = 12.dp,
        background = colors.card,
    )
    Label("Papel", formLabelStyle, colors.mutedForeground, Modifier.padding(bottom = 8.dp))
    Row(Modifier.padding(bottom = 12.dp).selectableGroup(), Arrangement.spacedBy(8.dp)) {
        RoleChip("Criança", form, UserRole.CHILD, Modifier.weight(1f))
        RoleChip("Adulto", form, UserRole.ADULT, Modifier.weight(1f))
    }
    form.error?.let { Label(it, errorStyle, colors.destructive, Modifier.padding(bottom = 8.dp)) }
}

@Composable
private fun RoleChip(text: String, form: MemberForm, role: UserRole, modifier: Modifier) {
    val colors = Theme.colors
    val chosen = form.role == role
    Pressable(
        onClick = { form.role = role },
        modifier = modifier,
        decoration = Modifier
            .background(if (chosen) colors.primaryTint else Color.Transparent, cardShape)
            .border(1.dp, if (chosen) colors.primary else colors.border, cardShape)
            .semantics { selected = chosen },
        enabled = !form.saving,
        role = Role.RadioButton,
        pressedAlpha = 1f,
    ) {
        Label(
            text,
            if (chosen) chosenChipStyle else chipStyle,
            if (chosen) colors.primary else colors.foreground,
            Modifier.padding(vertical = 13.dp),
        )
    }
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
    CheckRow("apagar também as mensagens", target.withChats, !target.busy) { target.withChats = !target.withChats }
}
