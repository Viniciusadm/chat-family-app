package com.archieapps.chatapp.ui.access

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val brandStyle = textStyle(26, FontWeight.SemiBold)
private val strongStyle = textStyle(16, FontWeight.SemiBold)
private val bodyStyle = textStyle(16)
private val smallStyle = textStyle(14)
private val hintStyle = textStyle(12)
private val modalTitleStyle = textStyle(18, FontWeight.SemiBold)
private val buttonShape = RoundedCornerShape(12.dp)
private val modalShape = RoundedCornerShape(16.dp)
private val tallPadding = PaddingValues(vertical = 16.dp)

@Composable
fun AccessScreen(viewModel: AccessViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.form != AccessForm.LOGIN) { viewModel.show(AccessForm.LOGIN) }
    Box(Modifier.behindOverlay(state.childOpen)) {
        Screen(padTop = true) {
            if (state.busy) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingDots() }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, top = 48.dp, end = 24.dp, bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Brand()
                    Column(Modifier.widthIn(max = 400.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (state.form) {
                            AccessForm.REGISTER -> RegisterFields(viewModel, state.error)
                            AccessForm.INVITE -> InviteFields(viewModel, state.error)
                            else -> LoginFields(viewModel, state.error)
                        }
                    }
                }
            }
        }
    }
    ChildCodeDialog(viewModel, state)
}

@Composable
private fun Brand() {
    val colors = Theme.colors
    Column(Modifier.padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(colors.primaryTint, CircleShape), contentAlignment = Alignment.Center) {
            Icon(R.drawable.ic_chatbubble_ellipses_outline, 36.dp, colors.primary)
        }
        Label("Família Chat", brandStyle, colors.foreground, Modifier.padding(top = 12.dp).semantics { heading() })
    }
}

@Composable
private fun LoginFields(viewModel: AccessViewModel, error: String?) {
    val colors = Theme.colors
    Field(viewModel.email, "E-mail", FieldKind.EMAIL)
    Field(viewModel.password, "Senha", FieldKind.PASSWORD)
    ErrorLabel(error)
    PrimaryButton("Entrar", viewModel.email.text.isNotBlank() && viewModel.password.text.isNotBlank(), viewModel::submit)
    GhostButton("Criar conta") { viewModel.show(AccessForm.REGISTER) }
    GhostButton("Tenho um convite") { viewModel.show(AccessForm.INVITE) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Divider(Modifier.weight(1f))
        Label("ou", hintStyle, colors.mutedForeground)
        Divider(Modifier.weight(1f))
    }
    Pressable(
        onClick = viewModel::openChild,
        modifier = Modifier.fillMaxWidth(),
        decoration = Modifier.border(1.dp, colors.border, buttonShape).padding(1.dp).padding(tallPadding),
        pressedAlpha = 0.85f,
    ) {
        Label("Entrar como criança", bodyStyle, colors.foreground)
    }
}

@Composable
private fun RegisterFields(viewModel: AccessViewModel, error: String?) {
    BackLink { viewModel.show(AccessForm.LOGIN) }
    Field(viewModel.name, "Seu nome", FieldKind.NAME)
    Field(viewModel.email, "E-mail", FieldKind.EMAIL)
    Field(viewModel.password, "Senha", FieldKind.NEW_PASSWORD)
    ErrorLabel(error)
    val ready = viewModel.name.text.isNotBlank() && viewModel.email.text.isNotBlank() && viewModel.password.text.isNotBlank()
    PrimaryButton("Criar conta", ready, viewModel::submit)
}

@Composable
private fun InviteFields(viewModel: AccessViewModel, error: String?) {
    BackLink { viewModel.show(AccessForm.LOGIN) }
    Field(viewModel.inviteCode, "Código do convite", FieldKind.CODE)
    Field(viewModel.email, "E-mail", FieldKind.EMAIL)
    Field(viewModel.password, "Senha", FieldKind.NEW_PASSWORD)
    ErrorLabel(error)
    val ready =
        viewModel.inviteCode.text.isNotBlank() && viewModel.email.text.isNotBlank() && viewModel.password.text.isNotBlank()
    PrimaryButton("Aceitar convite", ready, viewModel::submit)
}

@Composable
private fun ChildCodeDialog(viewModel: AccessViewModel, state: AccessState) {
    val colors = Theme.colors
    Overlay(visible = state.childOpen, onBack = viewModel::closeChild, backdropLabel = "Fechar") {
        Column(
            modifier = Modifier
                .imePadding()
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .shadow(8.dp, modalShape)
                .background(colors.card, modalShape)
                .pointerInput(Unit) {}
                .semantics { paneTitle = "Entrar como criança" }
                .padding(20.dp),
        ) {
            Label("Entrar como criança", modalTitleStyle, colors.foreground, Modifier.padding(bottom = 16.dp).semantics { heading() })
            Field(viewModel.childCode, "Código do usuário", FieldKind.CODE)
            ErrorLabel(state.childError)
            Label("Peça o código para um responsável", hintStyle, colors.mutedForeground, Modifier.padding(top = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                Pressable(viewModel::closeChild, decoration = Modifier.padding(12.dp), pressedAlpha = 0.85f) {
                    Label("Cancelar", bodyStyle, colors.mutedForeground)
                }
                Pressable(
                    onClick = viewModel::submitChild,
                    decoration = Modifier.background(colors.primary, buttonShape).padding(horizontal = 16.dp, vertical = 12.dp),
                    enabled = !state.childBusy && viewModel.childCode.text.isNotBlank(),
                    pressedAlpha = 0.85f,
                    disabledAlpha = 0.5f,
                ) {
                    Label("Entrar", strongStyle, colors.primaryForeground)
                }
            }
        }
    }
}

@Composable
private fun ErrorLabel(text: String?) {
    if (text != null) Label(text, smallStyle, Theme.colors.destructive, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = Theme.colors
    Pressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        decoration = Modifier.background(colors.primary, buttonShape).padding(tallPadding),
        enabled = enabled,
        pressedAlpha = 0.85f,
        disabledAlpha = 0.5f,
    ) {
        Label(text, strongStyle, colors.primaryForeground)
    }
}

@Composable
private fun GhostButton(text: String, onClick: () -> Unit) {
    Pressable(onClick, Modifier.fillMaxWidth(), decoration = Modifier.padding(vertical = 12.dp), pressedAlpha = 0.85f) {
        Label(text, bodyStyle, Theme.colors.mutedForeground)
    }
}

@Composable
private fun BackLink(onClick: () -> Unit) {
    val color = Theme.colors.mutedForeground
    Pressable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        pressedAlpha = 1f,
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(R.drawable.ic_chevron_back, 18.dp, color)
            Label("Voltar para login", smallStyle, color)
        }
    }
}

@Composable
private fun Divider(modifier: Modifier) {
    val hairline = with(LocalDensity.current) { 1f.toDp() }
    Box(modifier.height(hairline).background(Theme.colors.border))
}
