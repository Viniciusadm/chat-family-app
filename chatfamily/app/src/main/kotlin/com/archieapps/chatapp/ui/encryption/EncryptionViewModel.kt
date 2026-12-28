package com.archieapps.chatapp.ui.encryption

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import com.archieapps.chatapp.core.crypto.validatePasswordStrength
import com.archieapps.chatapp.data.keys.BackupState
import com.archieapps.chatapp.data.keys.KeyBackup
import com.archieapps.chatapp.data.keys.PasswordAlreadySetException
import com.archieapps.chatapp.data.keys.UnlockResult
import com.archieapps.chatapp.ui.components.Messenger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

private const val FAILURE = "Não foi possível concluir. Verifique sua conexão e tente novamente."
private const val NO_PASSWORD = "Sem senha configurada."

enum class PasswordForm { NONE, CREATE, CHANGE, UNLOCK }

data class EncryptionState(val form: PasswordForm = PasswordForm.NONE, val busy: Boolean = false, val error: String? = null)

class EncryptionViewModel(
    private val keyBackup: KeyBackup,
    private val messenger: Messenger,
    private val scope: CoroutineScope,
) : ViewModel() {
    private val current = MutableStateFlow(EncryptionState())

    val state: StateFlow<EncryptionState> = current.asStateFlow()
    val backup: StateFlow<BackupState> = keyBackup.state
    val oldPassword = TextFieldState()
    val password = TextFieldState()
    val confirmation = TextFieldState()

    fun show(form: PasswordForm) {
        for (field in listOf(oldPassword, password, confirmation)) field.clearText()
        current.value = EncryptionState(form)
    }

    fun submit() {
        val form = current.value.form
        val secret = password.text.toString()
        if (current.value.busy) return
        if (form == PasswordForm.UNLOCK && secret.isEmpty()) return
        if (form != PasswordForm.UNLOCK) {
            val problem = validatePasswordStrength(secret)
                ?: "As senhas não conferem.".takeIf { secret != confirmation.text.toString() }
                ?: "Digite a senha atual.".takeIf { form == PasswordForm.CHANGE && oldPassword.text.isEmpty() }
            if (problem != null) {
                fail(problem)
                return
            }
        }
        perform {
            when (form) {
                PasswordForm.CREATE -> create(secret)
                PasswordForm.CHANGE -> finish(keyBackup.change(oldPassword.text.toString(), secret), "Senha atual incorreta.", "Senha alterada")
                PasswordForm.UNLOCK -> finish(keyBackup.unlock(secret), "Senha incorreta.", null)
                PasswordForm.NONE -> Unit
            }
        }
    }

    fun lock() = keyBackup.lock()

    fun disable() = messenger.confirm(
        "Desativar senha",
        "Os backups serão apagados do servidor. Você não poderá restaurar conversas em outro aparelho " +
            "até criar uma nova senha. Continuar?",
        "Desativar",
    ) { perform { keyBackup.disable() } }

    private fun perform(block: suspend () -> Unit) {
        current.update { it.copy(busy = true, error = null) }
        scope.launch {
            try {
                block()
            } catch (_: IOException) {
                if (current.value.form == PasswordForm.UNLOCK) fail(FAILURE) else messenger.alert("Erro", FAILURE)
            } finally {
                current.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun create(secret: String) {
        try {
            keyBackup.create(secret)
        } catch (_: PasswordAlreadySetException) {
            keyBackup.refresh()
            show(PasswordForm.NONE)
            messenger.alert("Senha já configurada", "Esta conta já tem uma senha de criptografia, criada em outro aparelho.")
            return
        }
        show(PasswordForm.NONE)
        messenger.toast("Senha criada")
    }

    private fun finish(result: UnlockResult, wrongPassword: String, success: String?) = when (result) {
        UnlockResult.WRONG_PASSWORD -> fail(wrongPassword)
        UnlockResult.NO_PASSWORD -> fail(NO_PASSWORD)
        UnlockResult.DONE -> {
            show(PasswordForm.NONE)
            if (success != null) messenger.toast(success)
            Unit
        }
    }

    private fun fail(message: String) = current.update { it.copy(error = message) }
}
