package com.archieapps.chatapp

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.AudioAttachment
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.Reaction
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.ui.conversation.BubbleContent
import com.archieapps.chatapp.ui.conversation.ConversationRow
import com.archieapps.chatapp.ui.conversation.ConversationSource
import com.archieapps.chatapp.ui.conversation.MODIFY_WINDOW
import com.archieapps.chatapp.ui.conversation.ReactionChip
import com.archieapps.chatapp.ui.conversation.Receipt
import com.archieapps.chatapp.ui.conversation.Timeline
import com.archieapps.chatapp.ui.conversation.buildRows
import com.archieapps.chatapp.ui.conversation.conversationHeader
import com.archieapps.chatapp.ui.conversation.dayLabel
import com.archieapps.chatapp.ui.conversation.menuPosition
import com.archieapps.chatapp.ui.conversation.nextHeaderChange
import com.archieapps.chatapp.ui.conversation.nextTimelineChange
import com.archieapps.chatapp.ui.conversation.photoRatio
import com.archieapps.chatapp.ui.conversation.viewerPhotos
import com.archieapps.chatapp.ui.conversation.voiceAfter
import com.archieapps.chatapp.ui.voice.formatSeconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ConversationRowsTest {
    private val today = LocalDate.of(2026, 10, 14)
    private val noon = today.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val midnight = today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val dad = AppUser("eu", "t", "Pai", UserRole.ADULT)
    private val mom = AppUser("ana", "t", "Ana", UserRole.ADULT)
    private val kid = AppUser("bia", "t", "Bia", UserRole.CHILD)
    private val family = listOf(dad, mom, kid).associateBy { it.id }
    private val group = Chat("c", "t", listOf("eu", "ana", "bia"), true, "Família")

    private fun direct(other: String) = Chat("c", "t", listOf("eu", other), false, "")

    private fun message(id: String, sender: String = "eu", at: Long = noon, body: String = "oi") =
        Message(id, "c", sender, MessageType.TEXT, at, body)

    private fun source(chat: Chat = group, user: AppUser = dad, mutes: List<ChildMute> = emptyList(), online: Boolean = true) =
        ConversationSource(chat, user, family, mutes, online)

    private fun row(
        message: Message,
        source: ConversationSource = source(),
        reactions: List<Reaction> = emptyList(),
        closed: Boolean = false,
        blocked: Boolean = false,
        now: Long = noon,
    ) = buildRows(listOf(message), mapOf(message.id to reactions), source, closed, blocked, now, ZoneOffset.UTC)
        .first() as ConversationRow.Bubble

    @Test
    fun modifyingEndsWithTheHour() {
        val sent = message("a")
        val fresh = row(sent, now = noon + MODIFY_WINDOW)
        assertTrue(fresh.canEdit && fresh.canDelete)
        val change = nextTimelineChange(listOf(sent), "eu", noon, ZoneOffset.UTC)
        assertEquals(noon + MODIFY_WINDOW + 1, change)
        val old = row(sent, now = change)
        assertFalse(old.canEdit || old.canDelete)
        assertTrue(old.canReply && old.canReact)
        assertEquals(midnight, nextTimelineChange(listOf(sent), "eu", change, ZoneOffset.UTC))
        assertEquals(midnight, nextTimelineChange(listOf(message("b", "ana")), "eu", noon, ZoneOffset.UTC))
        assertFalse(row(message("b", "ana")).canDelete)
    }

    @Test
    fun onlyTheChangedBubbleIsRebuilt() {
        val messages = listOf(message("b", "ana", noon + 1), message("a"))
        fun rows(newest: List<Message>, reactions: Map<String, List<Reaction>> = emptyMap()) =
            buildRows(newest, reactions, source(), closed = false, blocked = false, noon + 5, ZoneOffset.UTC)
        val before = rows(messages)
        assertEquals(before, rows(listOf(message("c", "ana", noon + 2)) + messages).drop(1))
        val reacted = rows(messages, mapOf("a" to listOf(Reaction("ana", "👍"))))
        assertEquals(listOf(true, false, true), before.zip(reacted) { one, other -> one == other })
    }

    @Test
    fun receiptsFollowWhoRead() {
        fun receipt(chat: Chat, message: Message = message("a")) = row(message, source(chat)).receipt
        assertEquals(Receipt.SENT, receipt(group.copy(readUpTo = mapOf("ana" to noon))))
        assertEquals(Receipt.READ, receipt(group.copy(readUpTo = mapOf("ana" to noon, "bia" to noon + 1))))
        assertEquals(Receipt.SENDING, receipt(group, message("a").copy(status = MessageStatus.SENDING)))
        assertNull(receipt(group, message("a", "ana")))
        val failed = row(message("a").copy(status = MessageStatus.FAILED))
        assertNull(failed.receipt)
        assertTrue(failed.canRetry)
        assertEquals("oi, 12:00, não enviada", failed.description)
    }

    @Test
    fun deletedMessagesKeepNothingToTouch() {
        val deleted = row(message("a").copy(isDeleted = true, isEdited = true), reactions = listOf(Reaction("ana", "👍")))
        assertEquals(BubbleContent.Deleted, deleted.content)
        assertEquals("Mensagem apagada, 12:00", deleted.description)
        assertTrue(deleted.chips.isEmpty())
        assertFalse(deleted.canReact || deleted.canReply || deleted.canDelete || deleted.edited)
    }

    @Test
    fun voicesPlayInSequenceWhileTheSamePersonSpeaks() {
        fun voice(id: String, sender: String, at: Long) =
            message(id, sender, at).copy(type = MessageType.AUDIO, audio = AudioAttachment("u", null, 3.0))
        val yesterday = noon - 86_400_000
        val newest = listOf(
            message("texto", "ana", noon + 3),
            voice("d", "ana", noon + 2),
            voice("c", "bia", noon + 1),
            voice("b", "ana", noon),
            voice("a", "ana", yesterday),
        )
        val rows = buildRows(newest, emptyMap(), source(), closed = false, blocked = false, noon + 5, ZoneOffset.UTC)
        val timeline = Timeline(rows, today, hasOlder = false, lastSentAt = null)
        assertEquals("b", timeline.voiceAfter("a"))
        assertNull(timeline.voiceAfter("b"))
        assertNull(timeline.voiceAfter("c"))
        assertNull(timeline.voiceAfter("d"))
        assertNull(timeline.voiceAfter("sumiu"))
    }

    @Test
    fun viewerShowsTheOldestPhotoFirst() {
        fun photo(id: String, sender: String, at: Long, image: ImageAttachment) =
            message(id, sender, at).copy(type = MessageType.IMAGE, image = image)
        val newest = listOf(
            photo("c", "eu", noon + 2, ImageAttachment(null, null, null, 10, 10, 1)),
            photo("b", "eu", noon + 1, ImageAttachment(null, "/b.jpg", null, 200, 100, 1)),
            photo("a", "ana", noon, ImageAttachment("u", null, null, null, null, null)),
        )
        val photos = viewerPhotos(newest, source())
        assertEquals(listOf("a", "b"), photos.map { it.messageId })
        assertEquals(listOf("Ana", "Você"), photos.map { it.senderName })
        assertEquals(listOf(0f, 2f), photos.map { it.ratio })
        assertEquals(listOf(null, "/b.jpg"), photos.map { it.path })
    }

    @Test
    fun describesSendersMediaAndReactions() {
        val quoted = row(message("a", "ana").copy(isEdited = true), reactions = listOf(Reaction("ana", "👍"), Reaction("eu", "👍"), Reaction("bia", "🙏")))
        assertEquals("Ana:, oi, editada, 12:00", quoted.description)
        assertEquals(listOf(ReactionChip("👍", 2, true), ReactionChip("🙏", 1, false)), quoted.chips)
        assertNull(row(message("a", "ana"), source(direct("ana"))).sender)
        assertEquals("Participante", row(message("a", "sumiu")).sender?.name)
        val photo = message("a").copy(type = MessageType.IMAGE, image = ImageAttachment("u", null, null, 100, 1_000, 1))
        assertEquals(BubbleContent.Photo(null, 0.6f), row(photo).content)
        assertFalse(row(photo).canEdit)
        val voice = message("a").copy(type = MessageType.AUDIO, audio = AudioAttachment("u", null, 65.4))
        assertEquals(BubbleContent.Voice(65.4), row(voice).content)
        assertEquals(BubbleContent.VoiceOffline, row(voice, source(online = false)).content)
        assertEquals("1:05", formatSeconds(65.4))
        assertEquals(4f / 3f, photoRatio(null, 10), 0f)
    }

    @Test
    fun closedAndBlockedConversationsAreReadOnly() {
        val closed = row(message("a"), closed = true)
        assertFalse(closed.canReact || closed.canReply || closed.canEdit || closed.canDelete)
        val blocked = row(message("a"), blocked = true)
        assertFalse(blocked.canReply || blocked.canEdit)
        assertTrue(blocked.canReact && blocked.canDelete)
    }

    @Test
    fun headerExplainsWhoCanWrite() {
        val until = noon + 3_600_000
        fun header(source: ConversationSource, now: Long = noon) = conversationHeader(source, now, ZoneOffset.UTC)
        assertEquals("Família", header(source()).title)
        val gone = header(source(direct("sumiu").copy(name = "Tio")))
        assertTrue(gone.closed)
        assertEquals("Tio · Excluído", gone.title)
        assertFalse(header(ConversationSource(direct("sumiu"), dad, emptyMap(), emptyList(), true)).closed)
        val general = listOf(ChildMute("bia", "ana", MuteScope.ALL, until))
        val muted = source(direct("bia"), mutes = general)
        assertEquals("Bia", header(muted).child?.name)
        assertEquals("Silêncio em todas as conversas até 13:00", header(muted).childMute)
        assertEquals(until, nextHeaderChange(muted, noon, ZoneOffset.UTC))
        assertNull(header(muted, until).childMute)
        val own = listOf(ChildMute("bia", "eu", MuteScope.DIRECT, until))
        assertEquals("Silêncio só para você até 13:00", header(source(direct("bia"), mutes = own)).childMute)
        assertEquals("Pai pausou suas mensagens até 13:00.", header(source(direct("bia"), kid, own)).sendBlock)
        assertEquals("Você não pode enviar mensagens até 13:00.", header(source(user = kid, mutes = general)).sendBlock)
        assertNull(header(source(user = kid, mutes = own)).sendBlock)
        assertNull(header(source(direct("ana"), mutes = general)).child)
    }

    @Test
    fun daysFollowTheClock() {
        assertEquals("Hoje", dayLabel(today, today))
        assertEquals("Ontem", dayLabel(today, today.plusDays(1)))
    }

    @Test
    fun menuStaysOnTheScreen() {
        fun position(bubble: Rect) = menuPosition(bubble, 400f, 20f, hasActions = true, Density(1f))
        assertEquals(IntOffset(60, 252), position(Rect(100f, 400f, 300f, 450f)))
        assertEquals(IntOffset(8, 208), position(Rect(0f, 100f, 40f, 200f)))
        assertEquals(IntOffset(112, 252), position(Rect(380f, 400f, 400f, 450f)))
    }
}
