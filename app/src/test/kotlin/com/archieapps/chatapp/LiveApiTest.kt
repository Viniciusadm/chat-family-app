package com.archieapps.chatapp

import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.app.Endpoints
import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.Reaction
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.session.SignOutReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.awt.image.BufferedImage
import java.util.UUID
import javax.imageio.ImageIO

class LiveApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private inner class Phone(url: String) {
        val online = MutableStateFlow(true)
        val app = AppContainer(
            endpoints = Endpoints(url, url.replaceFirst("http", "ws") + "/realtime"),
            database = JdbcConnection().let { connection -> AppDatabase { connection } },
            secrets = SecretStore(MemorySecretFile(), FakeMasterKey()),
            media = MediaStorage(folder.newFolder()),
            online = online,
            foreground = MutableStateFlow(true),
            scope = scope,
        ).also { it.start() }
        val me: String get() = checkNotNull(app.session.activeUser()).id

        suspend fun send(chatId: String, body: String): String {
            val message = Message(UUID.randomUUID().toString(), chatId, me, MessageType.TEXT, System.currentTimeMillis(), body)
            app.outbox.send(message)
            return message.id
        }

        suspend fun message(id: String) = app.data.messages.message(id)

        suspend fun pending(): List<PendingDevice> {
            app.sync.refreshFamily()
            return app.data.members.pendingDevices(checkNotNull(app.session.activeUser()).tenantId)
        }

        suspend fun join(name: String, phone: Phone): String {
            app.administration.addMember(name, UserRole.CHILD)
            val tenant = checkNotNull(app.session.activeUser()).tenantId
            val code = app.data.members.members(tenant).first { it.user.name == name }.loginCode
            phone.app.session.childLogin(checkNotNull(code))
            return tenant
        }

        suspend fun chat(name: String): Chat? =
            app.data.chats.chats(checkNotNull(app.session.activeUser()).tenantId).firstOrNull { it.name == name }
    }

    private suspend fun until(what: String, condition: suspend () -> Boolean) {
        val startedAt = System.nanoTime()
        while (!condition()) {
            if (System.nanoTime() - startedAt > 15_000_000_000) throw AssertionError("Timed out waiting for $what")
            delay(5)
        }
        println("$what: ${(System.nanoTime() - startedAt) / 1_000_000} ms")
    }

    @Test
    fun adultAndChildTalkThroughTheRealApi() = runBlocking {
        val url = System.getenv("CHAT_API_URL")
        assumeNotNull(url)
        withTimeout(60_000) { talk(url) }
        scope.cancel()
    }

    private suspend fun talk(url: String) {
        val adult = Phone(url)
        val child = Phone(url)
        adult.app.session.state.first { it is SessionState.SignedOut }
        child.app.session.state.first { it is SessionState.SignedOut }
        adult.app.session.register("${UUID.randomUUID()}@exemplo.com", "Senha-de-teste-1", "Mãe")
        val tenant = adult.join("Ana", child)
        val deviceId = adult.pending().single().also { adult.app.administration.approve(it) }.id
        until("aprovação") { child.app.session.activeUser() != null }
        until("conversa") { adult.app.data.chats.chats(tenant).any { child.me in it.participants } }
        val chatId = adult.app.data.chats.chats(tenant).first { child.me in it.participants }.id
        until("conversa na criança") { child.app.data.chats.chat(chatId) != null }
        manageGroup(url, adult, child)

        val hello = adult.send(chatId, "oi, Ana 👋")
        until("texto decifrado pela criança") { child.message(hello)?.content == "oi, Ana 👋" }
        until("não lida") { child.app.data.chats.chat(chatId)?.unreadCount == 1 }
        child.app.outbox.read(chatId, child.me, checkNotNull(child.message(hello)).createdAt)
        until("leitura no adulto") { (adult.app.data.chats.chat(chatId)?.readUpTo?.get(child.me) ?: 0) >= checkNotNull(adult.message(hello)).createdAt }
        val answer = child.send(chatId, "oi, mãe")
        until("resposta da criança") { adult.message(answer)?.content == "oi, mãe" }

        adult.app.outbox.edit(hello, "oi, filha")
        until("edição na criança") { child.message(hello)?.let { it.content == "oi, filha" && it.isEdited } == true }
        val watching = scope.launch { adult.app.sync.follow(chatId) }
        child.app.outbox.react(chatId, hello, child.me, "❤️")
        until("reação no adulto") { adult.app.data.reactions.reactions(chatId)[hello] == listOf(Reaction(child.me, "❤️")) }
        watching.cancel()

        val photo = sendPhoto(child, chatId)
        until("foto baixada no adulto") { adult.message(photo)?.image?.localPath != null }
        val received = ImageIO.read(File(checkNotNull(adult.message(photo)?.image?.localPath)))
        assertEquals(64 to 48, received.width to received.height)
        adult.app.outbox.delete(hello)
        until("exclusão na criança") { child.message(hello)?.isDeleted == true }

        child.online.value = false
        delay(200)
        val missed = List(3) { adult.send(chatId, "enquanto estava fora $it") }
        until("envio com a criança fora") { missed.all { adult.message(it)?.status == MessageStatus.SENT } }
        child.online.value = true
        until("retorno da rede") { missed.all { child.message(it)?.content?.startsWith("enquanto") == true } }

        val profile = File(folder.newFolder(), "perfil.jpg")
        ImageIO.write(BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB), "jpg", profile)
        adult.app.profilePhotos.upload(profile)
        val photoUrl = checkNotNull(adult.app.session.activeUser()?.photoUrl)
        until("foto de perfil na criança") { child.app.data.members.member(adult.me)?.user?.photoUrl == photoUrl }
        assertEquals(80, ImageIO.read(child.app.photoFiles.file(photoUrl)).width)
        adult.app.profilePhotos.remove()
        until("foto removida na criança") { child.app.data.members.member(adult.me)?.user?.photoUrl == null }

        adult.app.administration.refuse(deviceId)
        until("sessão revogada") { child.app.session.state.value is SessionState.SignedOut }
        assertEquals(SessionState.SignedOut(SignOutReason.SESSION_ENDED), child.app.session.state.value)
    }

    private suspend fun manageGroup(url: String, adult: Phone, child: Phone) {
        val brother = Phone(url)
        brother.app.session.state.first { it is SessionState.SignedOut }
        val tenant = adult.join("Rui", brother)
        adult.app.administration.refuse(adult.pending().single().id)
        assertTrue(adult.pending().isEmpty())
        adult.app.administration.addMember("Tia", UserRole.ADULT)
        val members = adult.app.data.members.members(tenant).associate { it.user.name to it.user.id }
        val everyone = members.values.toList()
        assertEquals(4, everyone.size)

        adult.app.administration.createGroup("Família", everyone)
        until("grupo na criança") { child.chat("Família") != null }
        val chatId = checkNotNull(child.chat("Família")).id
        until("chave do grupo antes de qualquer mensagem") {
            child.app.keyExchange.prepare(chatId, canCreate = false)
        }
        val cover = File(folder.newFolder(), "grupo.jpg")
        ImageIO.write(BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB), "jpg", cover)
        adult.app.administration.savePhoto(chatId, cover)
        until("foto do grupo na criança") { child.chat("Família")?.photoUrl != null }
        adult.app.administration.removePhoto(chatId)
        until("foto do grupo removida") { child.chat("Família")?.photoUrl == null }

        adult.app.administration.deleteChild(members.getValue("Rui"), withChats = true)
        assertNull(adult.app.data.members.member(members.getValue("Rui")))
        adult.app.administration.updateGroup(chatId, "Casa", everyone)
        until("grupo renomeado sem quem saiu") { child.chat("Casa")?.participants?.size == 3 }

        val export = StringBuilder()
        val sent = List(3) { adult.send(chatId, "linha $it").also { delay(5) } }
        until("mensagens do grupo") { sent.all { child.message(it)?.content?.startsWith("linha") == true } }
        child.app.data.messages.export(chatId) { export.append(it.content).append(';') }
        assertEquals("linha 0;linha 1;linha 2;", export.toString())

        adult.app.administration.deleteGroup(chatId)
        assertNull(adult.app.data.chats.chat(chatId))
        until("grupo apagado na criança") { child.app.data.chats.chat(chatId) == null }
    }

    private suspend fun sendPhoto(phone: Phone, chatId: String): String {
        val id = UUID.randomUUID().toString()
        val bytes = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val file = File(phone.app.data.media.chatDirectory(MediaKind.IMAGE, chatId), "$id.jpg")
        file.parentFile!!.mkdirs()
        file.writeBytes(bytes)
        val image = ImageAttachment(null, file.path, file.path, 64, 48, bytes.size.toLong())
        phone.app.outbox.send(Message(id, chatId, phone.me, MessageType.IMAGE, System.currentTimeMillis(), image = image))
        until("foto enviada") { phone.message(id)?.status == MessageStatus.SENT }
        return id
    }
}
