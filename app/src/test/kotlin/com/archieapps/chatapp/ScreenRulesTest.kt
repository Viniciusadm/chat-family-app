package com.archieapps.chatapp

import com.archieapps.chatapp.core.network.ApiException
import com.archieapps.chatapp.core.network.OfflineException
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.ChatPreview
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.messages.SearchResult
import com.archieapps.chatapp.data.messages.SearchSnippet
import com.archieapps.chatapp.data.messages.SearchableMessage
import com.archieapps.chatapp.ui.access.AccessForm
import com.archieapps.chatapp.ui.access.accessErrorMessage
import com.archieapps.chatapp.ui.components.AlertButton
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.initials
import com.archieapps.chatapp.ui.home.chatRow
import com.archieapps.chatapp.ui.home.description
import com.archieapps.chatapp.ui.home.searchRow
import com.archieapps.chatapp.ui.theme.ThemeMode
import com.archieapps.chatapp.ui.theme.isDark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset

class ScreenRulesTest {
    private val today = LocalDate.of(2026, 10, 14)
    private val noon = today.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val members = listOf("eu" to "Pai", "ana" to "Ana Maria", "bia" to "Bia")
        .associate { (id, name) -> id to AppUser(id, "t", name, UserRole.ADULT, photoUrl = "foto-$id") }

    private fun chat(vararg participants: String, group: Boolean = false, name: String = "", last: ChatPreview? = null) =
        Chat("c", "t", participants.toList(), group, name, photoUrl = "grupo", lastMessage = last)

    private fun row(chat: Chat, known: Map<String, AppUser> = members) = chatRow(chat, "eu", known, today, ZoneOffset.UTC)

    @Test
    fun namesConversationsAndPicksPhotos() {
        val direct = row(chat("eu", "ana", last = ChatPreview("Oi", MessageType.TEXT, noon)))
        assertEquals(listOf("Ana Maria", "foto-ana", "Oi", "12:00"), listOf(direct.name, direct.photoUrl, direct.preview, direct.time))
        assertEquals("Ana Maria, última mensagem: Oi, 12:00", direct.description)
        val group = row(chat("eu", "ana", "bia", group = true, name = "Família", last = ChatPreview(null, MessageType.AUDIO, noon)))
        assertEquals(listOf("Família", "grupo", "Áudio"), listOf(group.name, group.photoUrl, group.preview))
        assertEquals("Ana Maria e Bia", row(chat("ana", "bia")).name)
        val unread = row(chat("eu", "ana").copy(unreadCount = 1))
        assertEquals("Ana Maria, 1 mensagem não lida", unread.description)
    }

    @Test
    fun marksDeletedPeopleOnlyWhenTheFamilyIsKnown() {
        val gone = chat("eu", "sumiu", name = "Tio")
        assertTrue(row(gone).deleted)
        assertFalse(row(gone, emptyMap()).deleted)
        assertFalse(row(gone.copy(isGroup = true)).deleted)
    }

    @Test
    fun labelsWhoSentEachResult() {
        fun result(sender: String) = SearchResult(SearchableMessage("m", "c", sender, "oi", noon), 1, SearchSnippet("oi", emptyList()))
        val group = chat("eu", "ana", "bia", group = true, name = "Família")
        assertEquals("Você", searchRow(result("eu"), group, "eu", members, today, ZoneOffset.UTC).sender)
        assertEquals("Ana Maria", searchRow(result("ana"), group, "eu", members, today, ZoneOffset.UTC).sender)
        assertNull(searchRow(result("ana"), chat("eu", "ana"), "eu", members, today, ZoneOffset.UTC).sender)
        assertEquals("Conversa", searchRow(result("ana"), null, "eu", members, today, ZoneOffset.UTC).chatName)
    }

    @Test
    fun explainsAccessErrors() {
        fun message(status: Int, form: AccessForm) = accessErrorMessage(ApiException(status, "raw"), form)
        assertEquals("E-mail ou senha inválidos.", message(401, AccessForm.LOGIN))
        assertEquals("Código inválido. Confira com um responsável.", message(401, AccessForm.CHILD))
        assertEquals("Código de convite inválido ou já utilizado.", message(401, AccessForm.INVITE))
        assertEquals("Este e-mail já possui uma conta. Faça login ou use outro e-mail.", message(409, AccessForm.REGISTER))
        assertTrue(message(429, AccessForm.CHILD).startsWith("Muitas tentativas"))
        assertTrue(message(503, AccessForm.CHILD).startsWith("Falha interna"))
        assertEquals("Erro ao criar conta", accessErrorMessage(IOException("raw"), AccessForm.REGISTER))
        assertTrue(accessErrorMessage(OfflineException(IOException()), AccessForm.LOGIN).startsWith("Não foi possível conectar"))
    }

    @Test
    fun queuesAlertsAndRunsEachButtonOnce() {
        val messenger = Messenger()
        var runs = 0
        val button = AlertButton("OK") { runs++ }
        messenger.alert("Um", buttons = listOf(button))
        messenger.alert("Dois")
        val first = messenger.alerts.value.first()
        repeat(2) { messenger.dismiss(first, button) }
        assertEquals(1, runs)
        assertEquals(listOf("Dois"), messenger.alerts.value.map { it.title })
    }

    @Test
    fun resolvesThemeAndInitials() {
        assertTrue(ThemeMode.SYSTEM.isDark(systemIsDark = true))
        assertFalse(ThemeMode.LIGHT.isDark(systemIsDark = true))
        assertEquals("AM", initials("  ana   maria souza "))
        assertEquals("", initials(" "))
    }
}
