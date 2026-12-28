package com.archieapps.chatapp.ui.access

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.network.OfflineException
import com.archieapps.chatapp.data.keys.KeyBackup
import com.archieapps.chatapp.data.keys.RestoreResult
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private val titleStyle = textStyle(22, FontWeight.SemiBold, align = TextAlign.Center)
private val messageStyle = textStyle(15, align = TextAlign.Center)
private val errorStyle = textStyle(14, align = TextAlign.Center)
private val skipStyle = textStyle(14)

data class RestoreState(val busy: Boolean = false, val error: String? = null)

class RestoreViewModel(
    private val backup: KeyBackup,
    private val messenger: Messenger,
    private val scope: CoroutineScope,
) : ViewModel() {
    private val current = MutableStateFlow(RestoreState())

    val state: StateFlow<RestoreState> = current.asStateFlow()
    val password = TextFieldState()

    fun clearError() = current.update { it.copy(error = null) }

    fun submit() {
        val secret = password.text.toString()
        if (current.value.busy || secret.isEmpty()) return
        current.value = RestoreState(busy = true)
        scope.launch {
            val error = restore(secret)
            withContext(Dispatchers.Main.immediate) {
                password.clearText()
                current.value = RestoreState(error = error)
            }
        }
    }

    fun skip() = messenger.confirm(
        "Pular restauração",
        "Sem a senha, você não poderá ler conversas antigas neste aparelho. " +
            "Mensagens novas continuarão funcionando. Continuar?",
        "Continuar mesmo assim",
        backup::dismissRestore,
    )

    private suspend fun restore(secret: String): String? {
        val result = try {
            backup.restore(secret)
        } catch (error: OfflineException) {
            return error.message
        } catch (_: IOException) {
            return "Não foi possível restaurar agora. Tente mais tarde."
        }
        when (result) {
            RestoreResult.WrongPassword -> return "Senha incorreta. Tente novamente."
            RestoreResult.NoPassword -> return "Não foi possível restaurar agora. Tente mais tarde."
            RestoreResult.NoBackups -> messenger.alert(
                "Sem backups",
                "Não há chaves para restaurar nesta conta. Você poderá conversar normalmente, " +
                    "mas mensagens antigas continuarão ilegíveis.",
            )
            is RestoreResult.Restored -> if (result.unreadable > 0) {
                messenger.alert(
                    "Restauração parcial",
                    "${result.unreadable} conversa(s) não puderam ser restauradas e continuarão ilegíveis neste aparelho.",
                )
            }
        }
        return null
    }
}

@Composable
fun RestoreScreen(viewModel: RestoreViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = Theme.colors
    LaunchedEffect(viewModel) { snapshotFlow { viewModel.password.text }.drop(1).filter { it.isNotEmpty() }.collect { viewModel.clearError() } }
    Screen(background = colors.muted, padTop = true) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.padding(bottom = 20.dp).size(80.dp).background(colors.primaryTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(R.drawable.ic_lock_closed_outline, 36.dp, colors.primary)
            }
            Label(
                "Restaurar conversas",
                titleStyle,
                colors.foreground,
                Modifier.padding(bottom = 8.dp).semantics { heading() },
            )
            Label(
                "Digite a senha de criptografia para restaurar suas conversas neste aparelho.",
                messageStyle,
                colors.mutedForeground,
                Modifier.padding(bottom = 24.dp).widthIn(max = 320.dp),
            )
            Field(
                state = viewModel.password,
                placeholder = "Senha",
                kind = FieldKind.PASSWORD,
                modifier = Modifier.widthIn(max = 360.dp),
                enabled = !state.busy,
                autofill = false,
                verticalPadding = 9.dp,
                minHeight = 48.dp,
                onSubmit = viewModel::submit,
            )
            state.error?.let {
                Label(
                    it,
                    errorStyle,
                    colors.destructive,
                    Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            ActionButton(
                text = "Restaurar",
                onClick = viewModel::submit,
                modifier = Modifier.padding(top = 16.dp).widthIn(max = 360.dp),
                enabled = viewModel.password.text.isNotEmpty(),
                busy = state.busy,
            )
            Pressable(
                onClick = viewModel::skip,
                modifier = Modifier.padding(top = 16.dp),
                decoration = Modifier.padding(8.dp),
                enabled = !state.busy,
                pressedAlpha = 1f,
            ) {
                Label("Esqueci a senha", skipStyle, colors.mutedForeground)
            }
        }
    }
}
