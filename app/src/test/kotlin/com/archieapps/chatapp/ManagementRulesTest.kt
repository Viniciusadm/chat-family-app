package com.archieapps.chatapp

import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Member
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.messages.exportFileName
import com.archieapps.chatapp.data.messages.exportLine
import com.archieapps.chatapp.ui.conversation.ConversationSource
import com.archieapps.chatapp.ui.info.commonGroups
import com.archieapps.chatapp.ui.info.formatBytes
import com.archieapps.chatapp.ui.info.infoState
import com.archieapps.chatapp.ui.management.Family
import com.archieapps.chatapp.ui.management.managementState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ManagementRulesTest {
    private val noon = LocalDate.of(2026, 11, 9).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val dad = AppUser("eu", "t", "Pai", UserRole.ADULT)
    private val mom = AppUser("ana", "t", "Ana", UserRole.ADULT)
    private val kid = AppUser("bia", "t", "Bia", UserRole.CHILD)
    private val elder = AppUser("alvaro", "t", "Álvaro", UserRole.CHILD)
    private val family = listOf(dad, mom, kid, elder)
    private val group = Chat("g", "t", listOf("bia", "alvaro", "ana", "eu", "sumiu"), true, "Família")
    private val direct = Chat("d", "t", listOf("eu", "bia"), false, "")

    private fun mute(child: String, by: String, scope: MuteScope) = ChildMute(child, by, scope, noon + 3_600_000)

    private fun state(chat: Chat, user: AppUser = dad, mutes: List<ChildMute> = emptyList(), chats: List<Chat> = listOf(group, direct)) =
        checkNotNull(infoState(ConversationSource(chat, user, family.associateBy { it.id }, mutes, true), chats, noon, ZoneOffset.UTC))

    private fun line(type: MessageType, body: String = "", edited: Boolean = false, failed: Boolean = false) = exportLine(
        Message("m", "g", "ana", type, noon, body, isEdited = edited, decryptionFailed = failed),
        "Ana",
        ZoneOffset.UTC,
    )

    @Test
    fun exportsOneLinePerMessage() {
        assertEquals("09/11/2026 12:00 - Ana: Oi!", line(MessageType.TEXT, "Oi!"))
        assertEquals("09/11/2026 12:00 - Ana: <imagem>", line(MessageType.IMAGE))
        assertEquals("09/11/2026 12:00 - Ana: <áudio>", line(MessageType.AUDIO))
        assertEquals("09/11/2026 12:00 - Ana: <mensagem indisponível>", line(MessageType.TEXT, failed = true))
        assertEquals("09/11/2026 12:00 - Ana: <mensagem indisponível>", line(MessageType.TEXT))
        assertEquals("09/11/2026 12:00 - Ana: Corrigido <editada>", line(MessageType.TEXT, "Corrigido", edited = true))
    }

    @Test
    fun buildsASafeFileName() {
        assertEquals("Conversa com Família Casa.txt", exportFileName("Família / Casa?"))
        assertEquals("Conversa com família.txt", exportFileName("  "))
    }

    @Test
    fun formatsSizesInPortuguese() {
        val sizes = listOf(0L, 512, 1_536, 99_500_000, 300L * 1024 * 1024)
        assertEquals(listOf("0 B", "512 B", "1,5 KB", "94,9 MB", "300 MB"), sizes.map(::formatBytes))
    }

    @Test
    fun findsCommonGroupsByName() {
        val chats = listOf(
            Chat("1", "t", listOf("eu", "bia"), true, "Viagem"),
            Chat("2", "t", listOf("eu", "bia", "ana"), true, "Casa"),
            Chat("3", "t", listOf("eu", "ana"), true, "Escola"),
            direct,
        )
        assertEquals(listOf("2", "1"), commonGroups(chats, "eu", "bia").map { it.chatId })
    }

    @Test
    fun listsMeFirstThenAdultsThenChildren() {
        val members = state(group).members
        assertEquals(listOf("Você", "Ana", "Álvaro", "Bia", "Participante"), members.map { it.title })
        assertNull(members.last().role)
    }

    @Test
    fun onlyAdultsManageGroupsAndChildren() {
        assertNotNull(state(group).group)
        assertNull(state(group, kid).group)
        assertEquals("Bia", state(direct).child?.name)
        assertNull(state(direct, kid).child)
        assertEquals("Criança", state(direct).subtitle)
        assertEquals("Adulto", state(direct, kid).subtitle)
        assertEquals("Grupo · 5 membros", state(group).subtitle)
    }

    @Test
    fun directMutesAreShownOnlyToTheAdultWhoSetThem() {
        val mutes = listOf(mute("bia", "eu", MuteScope.DIRECT), mute("alvaro", "ana", MuteScope.ALL))
        val seen = { user: AppUser -> state(group, user, mutes).members.associate { it.id to it.muted } }
        assertEquals("Silêncio para você até 13:00", seen(dad)["bia"])
        assertNull(seen(mom)["bia"])
        assertNull(seen(kid)["bia"])
        assertEquals("Silêncio geral até 13:00", seen(kid)["alvaro"])
    }

    @Test
    fun aDeletedContactClosesTheConversation() {
        val state = state(Chat("d", "t", listOf("eu", "sumiu"), false, "Léo"))
        assertTrue(state.closed)
        assertEquals("Conta excluída", state.subtitle)
        assertFalse(state(direct).closed)
    }

    @Test
    fun managementHidesDirectChatsWithDeletedPeople() {
        val state = managementState(
            Family(
                memberId = "eu",
                members = listOf(Member(dad, null), Member(kid, "ABC123")),
                devices = listOf(PendingDevice("12345678-9abc", "bia", "Bia", noon)),
                chats = listOf(group, direct, Chat("x", "t", listOf("eu", "sumiu"), false, "Léo")),
                mutes = listOf(mute("bia", "eu", MuteScope.ALL)),
            ),
            noon,
            ZoneOffset.UTC,
        )
        assertEquals(listOf("Família", "Bia"), state.chats.map { it.name })
        assertEquals(listOf(true, false), state.chats.map { it.group != null })
        assertEquals("12345678… · 12:00", state.devices.single().detail)
        assertEquals(listOf(null, "Silêncio geral até 13:00"), state.members.map { it.muted })
    }
}
