package com.archieapps.chatapp.data.push

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.keys.KeyExchange
import com.archieapps.chatapp.data.messages.sealedText
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.remote.MessagePage
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.sync.failureOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

data class IncomingPush(
    val tenantId: String,
    val chatId: String,
    val messageId: String,
    val senderId: String,
    val type: MessageType,
    val sealed: SealedText?,
) {
    companion object {
        fun from(data: Map<String, String>): IncomingPush? {
            val ciphertext = data["ciphertext"]
            val iv = data["iv"]
            return IncomingPush(
                tenantId = data["tenantId"] ?: return null,
                chatId = data["chatId"] ?: return null,
                messageId = data["messageId"] ?: return null,
                senderId = data["senderId"] ?: return null,
                type = MessageType.from(data["type"]),
                sealed = if (ciphertext != null && iv != null) SealedText(ciphertext, iv) else null,
            )
        }
    }
}

data class MessagePreview(val chatId: String, val messageId: String, val sender: String, val body: String)

class PushPreviews(
    private val api: Api,
    private val data: DataLayer,
    private val session: SessionManager,
    private val exchange: KeyExchange,
    private val timeout: Long = 8_000,
) {
    suspend fun preview(push: IncomingPush): MessagePreview? {
        session.state.first { it != SessionState.Loading }
        val user = session.activeUser() ?: return null
        if (push.tenantId != user.tenantId || push.senderId == user.id) return null
        val sender = data.members.member(push.senderId)?.user?.name
            ?: fetched { api.members(user.tenantId).find { it.user.id == push.senderId }?.user?.name }
        val body = when (push.type) {
            MessageType.AUDIO -> "Áudio"
            MessageType.IMAGE -> "Imagem"
            MessageType.TEXT -> text(push)?.takeIf { it.isNotBlank() }?.let(::previewOf) ?: "Nova mensagem"
        }
        if (session.activeUser()?.id != user.id) return null
        return MessagePreview(push.chatId, push.messageId, sender?.takeIf { it.isNotBlank() } ?: "Família", body)
    }

    private suspend fun text(push: IncomingPush): String? {
        push.sealed?.let { open(push.chatId, it) }?.let { return it }
        return fetched {
            if (data.keys.conversationKey(push.chatId) == null) {
                exchange.invalidateShares()
                exchange.repair(push.chatId)
            }
            val sealed = push.sealed ?: api.messages(push.chatId, MessagePage(before = FAR_FUTURE, limit = RECENT))
                .find { it.id == push.messageId }?.sealedText()
            sealed?.let { open(push.chatId, it) }
        }
    }

    private suspend fun open(chatId: String, sealed: SealedText): String? =
        data.keys.decrypt(chatId, listOf(sealed)).single()

    private suspend fun fetched(block: suspend () -> String?): String? {
        var result: String? = null
        withTimeoutOrNull(timeout) { failureOf { result = block() } }
        return result
    }

    private companion object {
        const val RECENT = 50
        const val FAR_FUTURE = "9999-01-01T00:00:00Z"
    }
}

private const val PREVIEW_LENGTH = 120

internal fun previewOf(text: String): String {
    if (text.length <= PREVIEW_LENGTH) return text
    val end = if (text[PREVIEW_LENGTH - 1].isHighSurrogate()) PREVIEW_LENGTH - 1 else PREVIEW_LENGTH
    return text.take(end) + "..."
}
