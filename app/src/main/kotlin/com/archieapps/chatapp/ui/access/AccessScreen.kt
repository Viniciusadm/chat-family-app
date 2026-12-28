package com.archieapps.chatapp.ui.access

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.ButtonKind
import com.archieapps.chatapp.ui.components.DialogCard
import com.archieapps.chatapp.ui.components.FamilyBubbles
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.TextButton
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val brandStyle = textStyle(34, FontWeight.Bold, align = TextAlign.Center)
private val formTitleStyle = textStyle(30, FontWeight.Bold, lineHeight = 36)
private val formHintStyle = textStyle(16, lineHeight = 22)
private val errorStyle = textStyle(15, FontWeight.SemiBold, lineHeight = 20)

@Composable
fun AccessScreen(viewModel: AccessViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.form != AccessForm.LOGIN) { viewModel.show(AccessForm.LOGIN) }
    Box(Modifier.behindOverlay(state.childOpen)) {
        Screen(padTop = true) {
            when {
                state.busy -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingDots() }
                state.form == AccessForm.REGISTER -> RegisterForm(viewModel, state.error)
                state.form == AccessForm.INVITE -> InviteForm(viewModel, state.error)
                else -> LoginForm(viewModel, state.error)
            }
        }
    }
    ChildCodeDialog(viewModel, state)
}

@Composable
private fun LoginForm(viewModel: AccessViewModel, error: String?) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        FamilyBubbles()
        Label("Família Chat", brandStyle, Theme.colors.foreground, Modifier.padding(top = 4.dp, bottom = 24.dp).semantics { heading() })
        Column(Modifier.widthIn(max = 400.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Field(viewModel.email, "E-mail", FieldKind.EMAIL)
            Field(viewModel.password, "Senha", FieldKind.PASSWORD)
            ErrorLabel(error)
            ActionButton(
                "Entrar",
                viewModel::submit,
                enabled = viewModel.email.text.isNotBlank() && viewModel.password.text.isNotBlank(),
            )
            ActionButton("Entrar como criança", viewModel::openChild, kind = ButtonKind.TONAL)
            FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceEvenly) {
                TextButton("Criar conta", { viewModel.show(AccessForm.REGISTER) })
                TextButton("Tenho um convite", { viewModel.show(AccessForm.INVITE) })
            }
        }
    }
}

@Composable
private fun FormPage(title: String, hint: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = Theme.colors
    Pressable(onBack, Modifier.padding(start = 8.dp, top = 8.dp).size(44.dp), label = "Voltar para login") {
        Icon(R.drawable.ic_arrow_back, 24.dp, colors.foreground)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 400.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Label(title, formTitleStyle, colors.foreground, Modifier.semantics { heading() })
            Label(hint, formHintStyle, colors.mutedForeground, Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}

@Composable
private fun RegisterForm(viewModel: AccessViewModel, error: String?) =
    FormPage("Criar conta", "Depois você adiciona o resto da família.", { viewModel.show(AccessForm.LOGIN) }) {
        Field(viewModel.name, "Seu nome", FieldKind.NAME)
        Field(viewModel.email, "E-mail", FieldKind.EMAIL)
        Field(viewModel.password, "Senha", FieldKind.NEW_PASSWORD)
        ErrorLabel(error)
        val ready = viewModel.name.text.isNotBlank() && viewModel.email.text.isNotBlank() && viewModel.password.text.isNotBlank()
        ActionButton("Criar conta", viewModel::submit, enabled = ready)
    }

@Composable
private fun InviteForm(viewModel: AccessViewModel, error: String?) =
    FormPage("Aceitar convite", "Use o código que você recebeu de alguém da família.", { viewModel.show(AccessForm.LOGIN) }) {
        Field(viewModel.inviteCode, "Código do convite", FieldKind.CODE)
        Field(viewModel.email, "E-mail", FieldKind.EMAIL)
        Field(viewModel.password, "Senha", FieldKind.NEW_PASSWORD)
        ErrorLabel(error)
        val ready =
            viewModel.inviteCode.text.isNotBlank() && viewModel.email.text.isNotBlank() && viewModel.password.text.isNotBlank()
        ActionButton("Aceitar convite", viewModel::submit, enabled = ready)
    }

@Composable
private fun ChildCodeDialog(viewModel: AccessViewModel, state: AccessState) {
    Overlay(visible = state.childOpen, onBack = viewModel::closeChild, backdropLabel = "Fechar") {
        DialogCard("Entrar como criança", Modifier.imePadding()) {
            Label("Peça o código para um responsável.", formHintStyle, Theme.colors.mutedForeground, Modifier.padding(bottom = 16.dp))
            Field(viewModel.childCode, "Código", FieldKind.CODE)
            if (state.childError != null) Box(Modifier.padding(top = 8.dp)) { ErrorLabel(state.childError) }
            Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(8.dp)) {
                ActionButton("Cancelar", viewModel::closeChild, Modifier.weight(1f), kind = ButtonKind.TONAL)
                ActionButton(
                    "Entrar",
                    viewModel::submitChild,
                    Modifier.weight(1f),
                    enabled = viewModel.childCode.text.isNotBlank(),
                    busy = state.childBusy,
                )
            }
        }
    }
}

@Composable
private fun ErrorLabel(text: String?) {
    if (text != null) Label(text, errorStyle, Theme.colors.destructive, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
