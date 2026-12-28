package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.ReplySnapshot

private const val MAX_PREVIEW_CHARS = 90

fun replyPreview(type: MessageType, content: String): String = when (type) {
    MessageType.AUDIO -> "Áudio"
    MessageType.IMAGE -> "Imagem"
    MessageType.TEXT -> {
        val text = splitWords(content).joinToString(" ")
        when {
            text.isEmpty() -> "Mensagem"
            text.length <= MAX_PREVIEW_CHARS -> text
            else -> text.take(text.safeCut(MAX_PREVIEW_CHARS - 1)) + "…"
        }
    }
}

fun createReplySnapshot(message: Message, senderName: String) = ReplySnapshot(
    messageId = message.id,
    senderId = message.senderId,
    senderName = senderName,
    type = message.type,
    preview = replyPreview(message.type, message.content),
)
