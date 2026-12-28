package com.archieapps.chatapp

import com.archieapps.chatapp.core.time.formatDayLabel
import com.archieapps.chatapp.core.time.formatMessageTime
import com.archieapps.chatapp.core.time.formatViewerTimestamp
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.members.childSendBlock
import com.archieapps.chatapp.data.members.findDirectMute
import com.archieapps.chatapp.data.members.findGeneralMute
import com.archieapps.chatapp.data.members.formatMuteUntil
import com.archieapps.chatapp.data.members.nextExpiry
import com.archieapps.chatapp.data.messages.TimelineItem
import com.archieapps.chatapp.data.messages.buildTimeline
import com.archieapps.chatapp.data.messages.createReplySnapshot
import com.archieapps.chatapp.data.messages.replyPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class RulesTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 10, 14)

    private fun at(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone)

    @Test
    fun formatsMessageTime() {
        assertEquals("09:05", formatMessageTime(at(2026, 10, 14, 9, 5), today))
        assertEquals("15:07", formatMessageTime(at(2026, 10, 14, 15, 7), today))
        assertEquals("00:00", formatMessageTime(at(2026, 10, 14, 0, 0), today))
        assertEquals("Ontem", formatMessageTime(at(2026, 10, 13, 23, 59), today))
        assertEquals("Ontem", formatMessageTime(at(2026, 9, 30, 20), LocalDate.of(2026, 10, 1)))
        assertEquals("Ontem", formatMessageTime(at(2025, 12, 31, 22), LocalDate.of(2026, 1, 1)))
        assertEquals("12/10", formatMessageTime(at(2026, 10, 12), today))
        assertEquals("03/01", formatMessageTime(at(2026, 1, 3), today))
        assertEquals("14/10/25", formatMessageTime(at(2025, 10, 14), today))
        assertEquals("13/09", formatMessageTime(at(2026, 9, 13), today))
    }

    @Test
    fun formatsViewerAndSeparatorDates() {
        assertEquals("Hoje 09:05", formatViewerTimestamp(at(2026, 10, 14, 9, 5), today))
        assertEquals("Ontem 18:20", formatViewerTimestamp(at(2026, 10, 13, 18, 20), today))
        assertEquals("2 de setembro 18:20", formatViewerTimestamp(at(2026, 9, 2, 18, 20), today))
        assertEquals("2 de novembro de 2025 18:20", formatViewerTimestamp(at(2025, 11, 2, 18, 20), today))
        assertEquals("Hoje", formatDayLabel(today, today))
        assertEquals("Ontem", formatDayLabel(today.minusDays(1), today))
        assertEquals("02 de setembro de 2026", formatDayLabel(LocalDate.of(2026, 9, 2), today))
    }

    @Test
    fun parsesServerTimestamps() {
        assertEquals(1794218400123, parseTimestamp("2026-11-09T10:00:00.123456Z"))
        assertEquals(1794218400000, parseTimestamp("2026-11-09T10:00:00+00:00"))
        assertNull(parseTimestamp(null))
        assertNull(parseTimestamp("ontem"))
    }

    @Test
    fun buildsTimelineWithOneSeparatorAfterEachDay() {
        fun message(id: String, date: ZonedDateTime) =
            Message(id, "c", "u", MessageType.TEXT, date.toInstant().toEpochMilli())
        val items = buildTimeline(
            listOf(message("3", at(2026, 10, 14)), message("2", at(2026, 10, 13, 23)), message("1", at(2026, 10, 13, 1))),
            zone,
        )
        assertEquals(listOf("3", "separator-2026-10-14", "2", "1", "separator-2026-10-13"), items.map(TimelineItem::key))
        assertEquals(emptyList<TimelineItem>(), buildTimeline(emptyList(), zone))
    }

    @Test
    fun buildsReplyPreviews() {
        assertEquals("Áudio", replyPreview(MessageType.AUDIO, "x"))
        assertEquals("Imagem", replyPreview(MessageType.IMAGE, "x"))
        assertEquals("Oi tudo bem?", replyPreview(MessageType.TEXT, "  Oi\n\n  tudo\tbem?  "))
        assertEquals("Mensagem", replyPreview(MessageType.TEXT, " \n\t "))
        assertEquals("a".repeat(90), replyPreview(MessageType.TEXT, "a".repeat(90)))
        assertEquals("b".repeat(89) + "…", replyPreview(MessageType.TEXT, "b".repeat(91)))
        assertEquals("b".repeat(88) + "…", replyPreview(MessageType.TEXT, "b".repeat(88) + "👍👍👍"))
        assertEquals(List(45) { "x" }.joinToString(" "), replyPreview(MessageType.TEXT, List(45) { "x" }.joinToString("     ")))
        val snapshot = createReplySnapshot(Message("m1", "c1", "u1", MessageType.TEXT, 0, "  Olá\n mundo "), "Maria")
        assertEquals(listOf("m1", "u1", "Maria", "Olá mundo"), listOf(snapshot.messageId, snapshot.senderId, snapshot.senderName, snapshot.preview))
    }

    private fun mute(scope: MuteScope = MuteScope.DIRECT, by: String = "adult", expiresAt: Long = 30, child: String = "child") =
        ChildMute(child, by, scope, expiresAt)

    private fun block(mutes: List<ChildMute>, isGroup: Boolean, vararg participants: String) =
        childSendBlock(mutes, "child", isGroup, participants.toList(), now = 0)

    @Test
    fun blocksOnlyTheMutedConversations() {
        val direct = listOf(mute())
        assertEquals(direct.single(), block(direct, false, "child", "adult"))
        assertNull(block(direct, false, "child", "other"))
        assertNull(block(direct, true, "child", "adult", "other"))
        val general = listOf(mute(), mute(MuteScope.ALL, "other", 10))
        assertEquals(MuteScope.ALL, block(general, false, "child", "adult")?.scope)
        assertEquals(MuteScope.ALL, block(general, true, "child", "adult", "other")?.scope)
        assertNull(block(listOf(mute(expiresAt = 0), mute(MuteScope.ALL, child = "sibling")), false, "child", "adult"))
    }

    @Test
    fun findsTheLatestMuteAndTheNextExpiry() {
        val mutes = listOf(mute(MuteScope.ALL, expiresAt = 10), mute(MuteScope.ALL, "other", 50), mute(by = "other"))
        assertEquals(50L, findGeneralMute(mutes, "child", 0)?.expiresAt)
        assertNull(findDirectMute(mutes, "child", "adult", 0))
        assertEquals("other", findDirectMute(mutes, "child", "other", 0)?.mutedById)
        assertEquals(20L, nextExpiry(listOf(mute(expiresAt = -5), mute(expiresAt = 40), mute(expiresAt = 20)), 0))
        assertNull(nextExpiry(emptyList(), 0))
        assertEquals("15:00", formatMuteUntil(at(2026, 10, 14, 15), today))
        assertEquals("amanhã 00:30", formatMuteUntil(at(2026, 10, 15, 0, 30), today))
    }
}
