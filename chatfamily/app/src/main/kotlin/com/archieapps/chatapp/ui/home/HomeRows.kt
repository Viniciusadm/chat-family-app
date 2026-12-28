package com.archieapps.chatapp.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.time.formatMessageTime
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.ChatPreview
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.messages.SearchResult
import com.archieapps.chatapp.data.messages.SearchSnippet
import java.time.LocalDate
import java.time.ZoneId

@Immutable
data class ChatRowState(
    val chatId: String,
    val name: String,
    val avatarName: String,
    val photoUrl: String?,
    @param:DrawableRes val icon: Int,
    val deleted: Boolean,
    val preview: String?,
    val time: String?,
    val unreadCount: Int,
)

@Immutable
data class SearchRowState(
    val messageId: String,
    val chatId: String,
    val chatName: String,
    val sender: String?,
    val mine: Boolean,
    val time: String,
    val snippet: SearchSnippet,
)

val ChatRowState.description: String
    get() = listOfNotNull(
        name,
        if (deleted) "excluído" else null,
        when (unreadCount) {
            0 -> null
            1 -> "1 mensagem não lida"
            else -> "$unreadCount mensagens não lidas"
        },
        if (preview.isNullOrEmpty()) null else "última mensagem: $preview",
        time,
    ).joinToString(", ")

fun chatDisplayName(chat: Chat, memberId: String, members: Map<String, AppUser>): String {
    if (chat.name.isNotBlank() || chat.participants.size != 2) return chat.name
    if (memberId in chat.participants) {
        val other = chat.participants.firstOrNull { it != memberId }
        return members[other]?.name ?: chat.name
    }
    val names = chat.participants.mapNotNull { id -> members[id]?.name?.takeIf { it.isNotBlank() } }
    return if (names.size == 2) names.joinToString(" e ") else chat.name
}

fun chatRow(
    chat: Chat,
    memberId: String,
    members: Map<String, AppUser>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): ChatRowState {
    val otherId = if (chat.isGroup) null else chat.participants.firstOrNull { it != memberId }
    val other = members[otherId]
    val name = chatDisplayName(chat, memberId, members)
    return ChatRowState(
        chatId = chat.id,
        name = name,
        avatarName = other?.name ?: name,
        photoUrl = if (chat.isGroup) chat.photoUrl else other?.photoUrl,
        icon = if (chat.isGroup) R.drawable.ic_people_outline else R.drawable.ic_chatbubble_ellipses_outline,
        deleted = members.isNotEmpty() && otherId != null && other == null && chat.participants.size == 2,
        preview = chat.lastMessage?.let(::previewText),
        time = chat.lastMessage?.let { formatMessageTime(it.sentAt.toLocalTime(zone), today) },
        unreadCount = chat.unreadCount,
    )
}

fun searchRow(
    result: SearchResult,
    chat: Chat?,
    memberId: String,
    members: Map<String, AppUser>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): SearchRowState {
    val message = result.message
    val mine = message.senderId == memberId
    return SearchRowState(
        messageId = message.id,
        chatId = message.chatId,
        chatName = chat?.let { chatDisplayName(it, memberId, members) } ?: "Conversa",
        sender = when {
            mine -> "Você"
            chat?.isGroup == true -> members[message.senderId]?.name
            else -> null
        },
        mine = mine,
        time = formatMessageTime(message.createdAt.toLocalTime(zone), today),
        snippet = result.snippet,
    )
}

private fun previewText(preview: ChatPreview): String = when (preview.type) {
    MessageType.AUDIO -> "Áudio"
    MessageType.IMAGE -> "Foto"
    MessageType.TEXT -> preview.text.orEmpty()
}
