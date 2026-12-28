package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageType
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val exportTime = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
private val forbiddenChars = Regex("""[\\/:*?"<>|]+""")
private val spaces = Regex("""\s+""")

fun exportLine(message: Message, sender: String, zone: ZoneId = ZoneId.systemDefault()): String {
    val body = when {
        message.type == MessageType.IMAGE -> "<imagem>"
        message.type == MessageType.AUDIO -> "<áudio>"
        message.decryptionFailed || message.content.isEmpty() -> "<mensagem indisponível>"
        message.isEdited -> "${message.content} <editada>"
        else -> message.content
    }
    return "${exportTime.format(message.createdAt.toLocalTime(zone))} - $sender: $body"
}

fun exportFileName(chatName: String): String {
    val safe = chatName.replace(forbiddenChars, "").replace(spaces, " ").trim()
    return "Conversa com ${safe.ifEmpty { "família" }}.txt"
}
