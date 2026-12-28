package com.archieapps.chatapp.ui.conversation

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.time.formatClockTime
import com.archieapps.chatapp.core.time.formatDayLabel
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.Reaction
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.members.childSendBlock
import com.archieapps.chatapp.data.members.findDirectMute
import com.archieapps.chatapp.data.members.findGeneralMute
import com.archieapps.chatapp.data.members.formatMuteUntil
import com.archieapps.chatapp.data.members.nextExpiry
import com.archieapps.chatapp.data.messages.TimelineItem
import com.archieapps.chatapp.data.messages.buildTimeline
import com.archieapps.chatapp.ui.home.chatDisplayName
import com.archieapps.chatapp.ui.photo.ViewerPhoto
import java.time.LocalDate
import java.time.ZoneId

const val MODIFY_WINDOW = 60 * 60 * 1_000L

private const val DEFAULT_RATIO = 4f / 3f
private const val MIN_RATIO = 0.6f
private const val MAX_RATIO = 2.4f

enum class Receipt(val label: String) { SENDING("enviando"), SENT("enviada"), READ("lida") }

@Immutable
sealed interface BubbleContent {
    data class Text(val text: String) : BubbleContent
    data class Photo(val path: String?, val ratio: Float) : BubbleContent
    data class Voice(val seconds: Double) : BubbleContent
    data object VoiceOffline : BubbleContent
    data object Undecipherable : BubbleContent
    data object Deleted : BubbleContent
}

@Immutable
data class ReactionChip(val emoji: String, val count: Int, val mine: Boolean)

@Immutable
data class SenderTag(val id: String, val name: String, val photoUrl: String?)

@Immutable
sealed interface ConversationRow {
    val key: String
    val day: LocalDate

    @Immutable
    data class Separator(override val key: String, override val day: LocalDate) : ConversationRow

    @Immutable
    data class Bubble(
        val messageId: String,
        override val day: LocalDate,
        val senderId: String,
        val mine: Boolean,
        val content: BubbleContent,
        val sender: SenderTag?,
        val quote: ReplySnapshot?,
        val time: String,
        val edited: Boolean,
        val receipt: Receipt?,
        val failed: Boolean,
        val reactions: List<Reaction>,
        val chips: List<ReactionChip>,
        val canReact: Boolean,
        val canReply: Boolean,
        val canEdit: Boolean,
        val canDelete: Boolean,
        val canRetry: Boolean,
        val description: String,
    ) : ConversationRow {
        override val key: String get() = messageId
        val deleted: Boolean get() = content == BubbleContent.Deleted
    }
}

@Immutable
data class Timeline(
    val rows: List<ConversationRow>,
    val today: LocalDate,
    val hasOlder: Boolean,
    val lastSentAt: Long?,
)

@Immutable
data class ChildTarget(val id: String, val name: String)

@Immutable
data class ConversationHeader(
    val title: String,
    val infoLabel: String,
    val avatarName: String,
    val photoUrl: String?,
    @param:DrawableRes val icon: Int,
    val isGroup: Boolean,
    val closed: Boolean,
    val sendBlock: String?,
    val child: ChildTarget?,
    val childMute: String?,
)

class ConversationSource(
    val chat: Chat?,
    val user: AppUser,
    val members: Map<String, AppUser>,
    val mutes: List<ChildMute>,
    val online: Boolean,
)

fun canModify(message: Message, memberId: String, now: Long): Boolean =
    message.senderId == memberId && !message.isDeleted && now - message.createdAt <= MODIFY_WINDOW

fun conversationHeader(source: ConversationSource, now: Long, zone: ZoneId = ZoneId.systemDefault()): ConversationHeader {
    val chat = source.chat
    val me = source.user
    val name = chat?.let { chatDisplayName(it, me.id, source.members) }.orEmpty()
    val isGroup = chat?.isGroup == true
    val otherId = if (chat == null || isGroup) null else chat.participants.firstOrNull { it != me.id }
    val other = source.members[otherId]
    val closed = source.members.isNotEmpty() && otherId != null && other == null && chat?.participants?.size == 2
    val today = now.toLocalTime(zone).toLocalDate()
    fun until(mute: ChildMute) = formatMuteUntil(mute.expiresAt.toLocalTime(zone), today)
    val block = if (chat != null && me.role == UserRole.CHILD) {
        childSendBlock(source.mutes, me.id, chat.isGroup, chat.participants, now)
    } else {
        null
    }
    val child = other?.takeIf { me.role == UserRole.ADULT && it.role == UserRole.CHILD }
    val childMute = child?.let {
        findGeneralMute(source.mutes, it.id, now) ?: findDirectMute(source.mutes, it.id, me.id, now)
    }
    return ConversationHeader(
        title = if (closed) "$name · Excluído" else name,
        infoLabel = if (isGroup) "Dados do grupo $name" else "Dados de $name",
        avatarName = other?.name ?: name,
        photoUrl = if (isGroup) chat.photoUrl else other?.photoUrl,
        icon = if (isGroup) R.drawable.ic_people_outline else R.drawable.ic_chatbubble_outline,
        isGroup = isGroup,
        closed = closed,
        sendBlock = block?.let {
            val reason = if (it.scope == MuteScope.ALL) {
                "Você não pode enviar mensagens"
            } else {
                "${source.members[it.mutedById]?.name ?: "Um adulto"} pausou suas mensagens"
            }
            "$reason até ${until(it)}."
        },
        child = child?.let { ChildTarget(it.id, it.name) },
        childMute = childMute?.let {
            "${if (it.scope == MuteScope.ALL) "Silêncio em todas as conversas" else "Silêncio só para você"} até ${until(it)}"
        },
    )
}

fun Timeline.voiceAfter(messageId: String): String? {
    val bubbles = rows.filterIsInstance<ConversationRow.Bubble>()
    val index = bubbles.indexOfFirst { it.messageId == messageId }
    val next = bubbles.getOrNull(index - 1) ?: return null
    return next.messageId.takeIf { next.content is BubbleContent.Voice && next.senderId == bubbles[index].senderId }
}

fun nextHeaderChange(source: ConversationSource, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    minOf(nextExpiry(source.mutes, now) ?: Long.MAX_VALUE, nextMidnight(now, zone))

fun nextTimelineChange(messages: List<Message>, memberId: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
    var next = nextMidnight(now, zone)
    for (message in messages) {
        if (message.senderId != memberId || message.isDeleted) continue
        val expiry = message.createdAt + MODIFY_WINDOW + 1
        if (expiry in (now + 1)..<next) next = expiry
    }
    return next
}

fun nextMidnight(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    now.toLocalTime(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

fun dayLabel(day: LocalDate, today: LocalDate): String =
    formatDayLabel(day, today).split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }

fun buildRows(
    newestFirst: List<Message>,
    reactions: Map<String, List<Reaction>>,
    source: ConversationSource,
    closed: Boolean,
    blocked: Boolean,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<ConversationRow> = buildTimeline(newestFirst, zone).map { item ->
    when (item) {
        is TimelineItem.DaySeparator -> ConversationRow.Separator(item.key, item.day)
        is TimelineItem.Entry -> bubble(item.message, item.day, reactions[item.message.id].orEmpty(), source, closed, blocked, now, zone)
    }
}

private fun bubble(
    message: Message,
    day: LocalDate,
    reactions: List<Reaction>,
    source: ConversationSource,
    closed: Boolean,
    blocked: Boolean,
    now: Long,
    zone: ZoneId,
): ConversationRow.Bubble {
    val memberId = source.user.id
    val mine = message.senderId == memberId
    val live = !message.isDeleted
    val content = content(message, source.online)
    val failed = live && message.status == MessageStatus.FAILED
    val receipt = if (mine && live && !failed) receipt(message, source.chat) else null
    val sender = if (source.chat?.isGroup == true && !mine) {
        val member = source.members[message.senderId]
        SenderTag(message.senderId, member?.name ?: "Participante", member?.photoUrl)
    } else {
        null
    }
    val time = formatClockTime(message.createdAt.toLocalTime(zone))
    val modifiable = !closed && canModify(message, memberId, now)
    val edited = message.isEdited && live
    return ConversationRow.Bubble(
        messageId = message.id,
        day = day,
        senderId = message.senderId,
        mine = mine,
        content = content,
        sender = sender,
        quote = message.replyTo.takeIf { live },
        time = time,
        edited = edited,
        receipt = receipt,
        failed = failed,
        reactions = if (live) reactions else emptyList(),
        chips = if (live && !closed) reactionChips(reactions, memberId) else emptyList(),
        canReact = live && !closed,
        canReply = live && !closed && !blocked,
        canEdit = modifiable && !blocked && message.type == MessageType.TEXT,
        canDelete = modifiable,
        canRetry = failed && !closed,
        description = listOfNotNull(
            sender?.let { "${it.name}:" },
            describe(content),
            if (edited) "editada" else null,
            time,
            if (failed) "não enviada" else receipt?.label,
        ).joinToString(", "),
    )
}

private fun content(message: Message, online: Boolean): BubbleContent = when {
    message.isDeleted -> BubbleContent.Deleted
    message.image != null -> BubbleContent.Photo(
        path = message.image.localPath ?: message.image.pendingSource,
        ratio = photoRatio(message.image.width, message.image.height),
    )
    message.audio != null ->
        if (message.audio.localPath == null && !online) {
            BubbleContent.VoiceOffline
        } else {
            BubbleContent.Voice(message.audio.durationSeconds?.takeIf(Double::isFinite) ?: 0.0)
        }
    message.decryptionFailed -> BubbleContent.Undecipherable
    else -> BubbleContent.Text(message.content)
}

private fun describe(content: BubbleContent): String = when (content) {
    is BubbleContent.Text -> content.text
    is BubbleContent.Photo -> "Imagem"
    is BubbleContent.Voice -> "Mensagem de voz"
    BubbleContent.VoiceOffline -> "Áudio indisponível offline"
    BubbleContent.Undecipherable -> "Não foi possível decifrar esta mensagem."
    BubbleContent.Deleted -> "Mensagem apagada"
}

fun photoRatio(width: Int?, height: Int?): Float {
    if (width == null || height == null || width <= 0 || height <= 0) return DEFAULT_RATIO
    return (width.toFloat() / height).coerceIn(MIN_RATIO, MAX_RATIO)
}

private fun receipt(message: Message, chat: Chat?): Receipt {
    if (message.status == MessageStatus.SENDING) return Receipt.SENDING
    val participants = chat?.participants.orEmpty()
    if (participants.isEmpty()) return Receipt.SENT
    val read = participants.all { it == message.senderId || (chat?.readUpTo?.get(it) ?: Long.MIN_VALUE) >= message.createdAt }
    return if (read) Receipt.READ else Receipt.SENT
}

private fun reactionChips(reactions: List<Reaction>, memberId: String): List<ReactionChip> {
    if (reactions.isEmpty()) return emptyList()
    return reactions.groupBy { it.emoji }.map { (emoji, group) ->
        ReactionChip(emoji, group.size, group.any { it.userId == memberId })
    }
}

fun viewerPhotos(newestFirst: List<Message>, source: ConversationSource): List<ViewerPhoto> = newestFirst.asReversed().mapNotNull { message ->
    val image = message.image?.takeIf { it.source != null } ?: return@mapNotNull null
    val mine = message.senderId == source.user.id
    val width = image.width ?: 0
    val height = image.height ?: 0
    ViewerPhoto(
        messageId = message.id,
        path = image.localPath ?: image.pendingSource,
        ratio = if (width > 0 && height > 0) width.toFloat() / height else 0f,
        senderName = if (mine) "Você" else source.members[message.senderId]?.name ?: "Participante",
        mine = mine,
        createdAt = message.createdAt,
    )
}
