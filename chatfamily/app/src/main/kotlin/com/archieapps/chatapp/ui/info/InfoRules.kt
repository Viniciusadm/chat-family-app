package com.archieapps.chatapp.ui.info

import androidx.compose.runtime.Immutable
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.muteLabel
import com.archieapps.chatapp.ui.conversation.ChildTarget
import com.archieapps.chatapp.ui.conversation.ConversationSource
import com.archieapps.chatapp.ui.conversation.conversationHeader
import com.archieapps.chatapp.ui.home.chatDisplayName
import com.archieapps.chatapp.ui.management.GroupTarget
import com.archieapps.chatapp.ui.management.Person
import java.text.Collator
import java.time.ZoneId
import java.util.Locale

private val brazil: Locale = Locale.forLanguageTag("pt-BR")
private val units = listOf("B", "KB", "MB", "GB")

@Immutable
data class InfoMember(
    val id: String,
    val title: String,
    val name: String,
    val photoUrl: String?,
    val role: UserRole?,
    val muted: String?,
    val self: Boolean,
)

@Immutable
data class InfoGroup(val chatId: String, val name: String, val photoUrl: String?, val size: Int)

@Immutable
data class InfoState(
    val name: String,
    val avatarName: String,
    val subtitle: String,
    val photoUrl: String?,
    val isGroup: Boolean,
    val closed: Boolean,
    val canReply: Boolean,
    val child: ChildTarget?,
    val childMuted: Boolean,
    val members: List<InfoMember>,
    val commonGroups: List<InfoGroup>,
    val group: GroupTarget?,
    val people: List<Person>,
)

fun infoState(source: ConversationSource, chats: List<Chat>, now: Long, zone: ZoneId = ZoneId.systemDefault()): InfoState? {
    val chat = source.chat ?: return null
    val me = source.user
    val adult = me.role == UserRole.ADULT
    val header = conversationHeader(source, now, zone)
    val otherId = if (chat.isGroup) null else chat.participants.firstOrNull { it != me.id }
    return InfoState(
        name = chatDisplayName(chat, me.id, source.members),
        avatarName = header.avatarName,
        subtitle = when {
            chat.isGroup -> "Grupo · ${chat.participants.size} membros"
            header.closed -> "Conta excluída"
            source.members[otherId]?.role == UserRole.CHILD -> "Criança"
            else -> "Adulto"
        },
        photoUrl = header.photoUrl,
        isGroup = chat.isGroup,
        closed = header.closed,
        canReply = header.sendBlock == null,
        child = header.child,
        childMuted = header.childMute != null,
        members = if (chat.isGroup) members(source, chat, now, zone) else emptyList(),
        commonGroups = otherId?.let { commonGroups(chats, me.id, it) }.orEmpty(),
        group = if (adult && chat.isGroup) GroupTarget(chat.id, chat.name, chat.photoUrl, chat.participants) else null,
        people = source.members.values.map { Person(it.id, it.name) },
    )
}

private fun members(source: ConversationSource, chat: Chat, now: Long, zone: ZoneId): List<InfoMember> {
    val me = source.user
    val collator = Collator.getInstance(brazil)
    val order = compareBy<InfoMember> { !it.self }.thenBy { it.role != UserRole.ADULT }.thenComparing({ it.name }, collator)
    return chat.participants.map { id ->
        val profile = source.members[id]
        val self = id == me.id
        InfoMember(
            id = id,
            title = if (self) "Você" else profile?.name ?: "Participante",
            name = profile?.name ?: "Participante",
            photoUrl = profile?.photoUrl,
            role = profile?.role,
            muted = if (profile?.role == UserRole.CHILD) {
                muteLabel(source.mutes, id, me.id.takeIf { me.role == UserRole.ADULT }, now, zone)
            } else {
                null
            },
            self = self,
        )
    }.sortedWith(order)
}

fun commonGroups(chats: List<Chat>, memberId: String, otherId: String): List<InfoGroup> = chats
    .filter { it.isGroup && memberId in it.participants && otherId in it.participants }
    .map { InfoGroup(it.id, it.name, it.photoUrl, it.participants.size) }
    .sortedWith(compareBy(Collator.getInstance(brazil)) { it.name })

fun formatBytes(bytes: Long): String {
    var value = maxOf(0, bytes).toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(brazil, if (unit == 0 || value >= 100) "%,.0f" else "%.1f", value) + " " + units[unit]
}
