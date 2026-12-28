package com.archieapps.chatapp.ui.conversation

import android.content.Context
import android.database.sqlite.SQLiteException
import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.data.messages.exportFileName
import com.archieapps.chatapp.data.messages.exportLine
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.shareFile
import com.archieapps.chatapp.ui.home.chatDisplayName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class ConversationTools(
    private val container: AppContainer,
    private val messenger: Messenger,
    private val context: Context,
) {
    private val data = container.data
    private val working = MutableStateFlow<String?>(null)

    val exportingChat: StateFlow<String?> = working.asStateFlow()

    fun export(chatId: String) {
        if (!working.compareAndSet(null, chatId)) return
        container.scope.launch {
            try {
                val file = write(chatId)
                if (file == null) {
                    messenger.alert("Nada para exportar", "Esta conversa ainda não tem mensagens.")
                } else if (!shareFile(context, file, "text/plain", "Exportar conversa")) {
                    alertFailure()
                }
            } catch (_: IOException) {
                alertFailure()
            } catch (_: SQLiteException) {
                alertFailure()
            } finally {
                working.value = null
            }
        }
    }

    fun clear(chatId: String) = messenger.confirm(
        "Limpar conversa?",
        "As mensagens, fotos e áudios desta conversa serão apagados só deste aparelho. Os outros participantes continuam vendo tudo.",
        "Limpar",
    ) {
        container.scope.launch {
            try {
                data.messages.clearChat(chatId)
                messenger.toast("Conversa limpa neste aparelho")
            } catch (_: SQLiteException) {
                messenger.alert("Não foi possível limpar", "Tente novamente.")
            }
        }
    }

    private fun alertFailure() = messenger.alert("Não foi possível exportar", "Tente novamente em instantes.")

    private suspend fun write(chatId: String): File? {
        val user = container.signedInUser()
        val members = data.members.members(user.tenantId).associate { it.user.id to it.user }
        val name = data.chats.chat(chatId)?.let { chatDisplayName(it, user.id, members) }.orEmpty()
        val file = withContext(Dispatchers.IO) { data.media.newExport(chatId, exportFileName(name)) }
        var empty = true
        file.bufferedWriter().use { output ->
            data.messages.export(chatId) { message ->
                if (!empty) output.write("\n")
                empty = false
                val sender = if (message.senderId == user.id) user.name else members[message.senderId]?.name
                output.write(exportLine(message, sender ?: "Participante"))
            }
        }
        return file.takeUnless { empty }
    }
}
