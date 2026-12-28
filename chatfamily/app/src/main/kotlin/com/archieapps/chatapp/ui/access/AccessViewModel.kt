package com.archieapps.chatapp.ui.access

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.chatapp.core.network.ApiException
import com.archieapps.chatapp.core.network.OfflineException
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.session.SignOutReason
import com.archieapps.chatapp.ui.components.Messenger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

enum class AccessForm(val failure: String) {
    LOGIN("Erro ao entrar"),
    REGISTER("Erro ao criar conta"),
    INVITE("Erro ao aceitar convite"),
    CHILD("Erro ao entrar"),
}

data class AccessState(
    val form: AccessForm = AccessForm.LOGIN,
    val busy: Boolean = false,
    val error: String? = null,
    val childOpen: Boolean = false,
    val childBusy: Boolean = false,
    val childError: String? = null,
)

fun accessErrorMessage(error: IOException, form: AccessForm): String = when {
    error is OfflineException -> error.message.orEmpty()
    error !is ApiException -> form.failure
    error.status == 429 -> "Muitas tentativas. Aguarde alguns minutos e tente novamente."
    error.status >= 500 -> "Falha interna no servidor. Tente novamente em instantes."
    form == AccessForm.CHILD -> "Código inválido. Confira com um responsável."
    error.status == 401 && form == AccessForm.INVITE -> "Código de convite inválido ou já utilizado."
    error.status == 400 -> "Confira os dados informados. A senha precisa ter pelo menos 8 caracteres."
    error.status == 401 -> "E-mail ou senha inválidos."
    error.status == 409 -> "Este e-mail já possui uma conta. Faça login ou use outro e-mail."
    else -> form.failure
}

class AccessViewModel(private val session: SessionManager, messenger: Messenger) : ViewModel() {
    private val current = MutableStateFlow(AccessState())

    val state: StateFlow<AccessState> = current.asStateFlow()
    val name = TextFieldState()
    val email = TextFieldState()
    val password = TextFieldState()
    val inviteCode = TextFieldState()
    val childCode = TextFieldState()

    init {
        val ended = session.state.value as? SessionState.SignedOut
        if (ended?.reason == SignOutReason.ACCOUNT_DELETED) {
            messenger.alert("Conta removida", "A conta foi apagada.")
        }
    }

    fun show(form: AccessForm) = current.update { it.copy(form = form, error = null) }

    fun submit() {
        val form = current.value.form
        val code = inviteCode.trimmed()
        val fullName = name.trimmed()
        val address = email.trimmed()
        val secret = password.text.toString()
        if (current.value.busy || address.isEmpty() || secret.isBlank()) return
        if (form == AccessForm.REGISTER && fullName.isEmpty() || form == AccessForm.INVITE && code.isEmpty()) return
        current.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                when (form) {
                    AccessForm.REGISTER -> session.register(address, secret, fullName)
                    AccessForm.INVITE -> session.acceptInvite(code, address, secret)
                    else -> session.login(address, secret)
                }
                password.clearText()
            } catch (error: IOException) {
                current.update { it.copy(busy = false, error = accessErrorMessage(error, form)) }
            }
        }
    }

    fun openChild() = current.update { it.copy(childOpen = true, childError = null) }

    fun closeChild() = current.update { it.copy(childOpen = false) }

    fun submitChild() {
        val code = childCode.trimmed()
        if (current.value.childBusy || code.isEmpty()) return
        current.update { it.copy(childBusy = true, childError = null) }
        viewModelScope.launch {
            try {
                session.childLogin(code)
            } catch (error: IOException) {
                current.update { it.copy(childBusy = false, childError = accessErrorMessage(error, AccessForm.CHILD)) }
            }
        }
    }

    private fun TextFieldState.trimmed() = text.toString().trim()
}
