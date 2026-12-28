package com.archieapps.chatapp.ui.encryption

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.keys.BackupProgress
import com.archieapps.chatapp.data.keys.BackupState
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.AppHeader
import com.archieapps.chatapp.ui.components.ButtonKind
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val statusStyle = textStyle(15, FontWeight.SemiBold)
private val bodyStyle = textStyle(14, lineHeight = 20)
private val centeredTextStyle = textStyle(14, lineHeight = 20, align = TextAlign.Center)
private val hintStyle = textStyle(12, lineHeight = 16)
private val smallStyle = textStyle(14)
private val statusShape = RoundedCornerShape(12.dp)

@Composable
fun EncryptionScreen(viewModel: EncryptionViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    BackHandler(enabled = state.form != PasswordForm.NONE && !state.busy) { viewModel.show(PasswordForm.NONE) }
    Screen {
        AppHeader("Senha de criptografia", onBack)
        val progress = backup.progress
        if (progress != null) {
            Progress(progress)
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 16.dp),
            ) {
                Status(backup)
                Label(
                    "A senha protege o backup das chaves das conversas no servidor. O servidor nunca vê a senha " +
                        "nem as chaves abertas. Se esquecer, conversas antigas não poderão ser restauradas em outros aparelhos.",
                    bodyStyle,
                    Theme.colors.mutedForeground,
                    Modifier.padding(bottom = 24.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.form == PasswordForm.NONE) Actions(viewModel, backup, state.busy) else Form(viewModel, state)
                }
            }
        }
    }
}

@Composable
private fun Status(backup: BackupState) {
    val colors = Theme.colors
    val icon = when {
        !backup.hasPassword -> R.drawable.ic_lock_open_outline
        backup.unlocked -> R.drawable.ic_shield_checkmark_outline
        else -> R.drawable.ic_shield_outline
    }
    val text = when {
        !backup.hasPassword -> "Sem senha configurada"
        backup.unlocked -> "Senha configurada (desbloqueada nesta sessão)"
        else -> "Senha configurada"
    }
    Row(
        modifier = Modifier
            .padding(bottom = 16.dp)
            .fillMaxWidth()
            .background(colors.muted, statusShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 22.dp, if (backup.hasPassword && backup.unlocked) colors.primary else colors.mutedForeground)
        Label(text, statusStyle, colors.foreground, Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun Actions(viewModel: EncryptionViewModel, backup: BackupState, busy: Boolean) {
    if (!backup.hasPassword) {
        ActionButton("Criar senha", { viewModel.show(PasswordForm.CREATE) })
        return
    }
    if (backup.unlocked) {
        ActionButton("Bloquear agora", viewModel::lock, kind = ButtonKind.OUTLINE, weight = FontWeight.SemiBold)
    } else {
        ActionButton("Desbloquear nesta sessão", { viewModel.show(PasswordForm.UNLOCK) })
    }
    ActionButton(
        "Alterar senha",
        { viewModel.show(PasswordForm.CHANGE) },
        kind = ButtonKind.OUTLINE,
        weight = FontWeight.SemiBold,
        enabled = !busy,
    )
    ActionButton("Desativar senha", viewModel::disable, kind = ButtonKind.DANGER, enabled = !busy)
}

@Composable
private fun Form(viewModel: EncryptionViewModel, state: EncryptionState) {
    val colors = Theme.colors
    val unlocking = state.form == PasswordForm.UNLOCK
    if (state.form == PasswordForm.CHANGE) PasswordField(viewModel.oldPassword, "Senha atual", state.busy)
    PasswordField(viewModel.password, if (unlocking) "Senha" else "Nova senha", state.busy)
    if (!unlocking) {
        PasswordField(viewModel.confirmation, "Confirmar senha", state.busy)
        Label(
            "Mínimo 8 caracteres com letra maiúscula, minúscula, número e caractere especial.",
            hintStyle,
            colors.mutedForeground,
        )
    }
    state.error?.let { Label(it, smallStyle, colors.destructive, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    val action = when (state.form) {
        PasswordForm.CREATE -> "Salvar"
        PasswordForm.CHANGE -> "Alterar"
        else -> "Desbloquear"
    }
    ActionButton(action, viewModel::submit, busy = state.busy)
    Pressable(
        onClick = { viewModel.show(PasswordForm.NONE) },
        modifier = Modifier.fillMaxWidth(),
        decoration = Modifier.padding(vertical = 12.dp),
        enabled = !state.busy,
        pressedAlpha = 1f,
    ) {
        Label("Cancelar", smallStyle, colors.mutedForeground)
    }
}

@Composable
private fun PasswordField(field: TextFieldState, placeholder: String, busy: Boolean) = Field(
    state = field,
    placeholder = placeholder,
    kind = FieldKind.PASSWORD,
    enabled = !busy,
    autofill = false,
    verticalPadding = 9.dp,
    minHeight = 48.dp,
)

@Composable
private fun Progress(progress: BackupProgress) {
    val colors = Theme.colors
    val (title, counts) = when (progress) {
        BackupProgress.Deriving -> "Derivando chave..." to null
        is BackupProgress.Saving -> "Salvando backup das conversas..." to (progress.done to progress.total)
        is BackupProgress.Restoring -> "Restaurando conversas..." to (progress.done to progress.total)
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spinner(colors.primary, large = true)
        Label(title, statusStyle, colors.foreground, Modifier.padding(top = 20.dp).semantics { liveRegion = LiveRegionMode.Polite })
        Label(
            "Você pode sair desta tela, mas não feche o app.",
            centeredTextStyle,
            colors.mutedForeground,
            Modifier.padding(top = 8.dp),
        )
        if (counts != null) {
            val (done, total) = counts
            val fraction = if (total == 0) 1f else done.toFloat() / total
            Box(Modifier.padding(top = 24.dp).fillMaxWidth(0.8f).height(8.dp).clip(CircleShape).background(colors.muted)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(colors.primary, RoundedCornerShape(4.dp)))
            }
            Label("$done de $total", smallStyle, colors.mutedForeground, Modifier.padding(top = 8.dp))
        }
    }
}
