package com.archieapps.chatapp

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.encryptText
import com.archieapps.chatapp.core.crypto.fromBase64
import com.archieapps.chatapp.core.crypto.generateConversationKey
import com.archieapps.chatapp.core.crypto.publicKeyFromPrivate
import com.archieapps.chatapp.core.crypto.toBase64
import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.SqlConnection
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.core.database.userTables
import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.AudioAttachment
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.Member
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.PendingOp
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.data.Session
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.chats.RemoteChat
import com.archieapps.chatapp.data.keys.ShareRecipients
import com.archieapps.chatapp.data.messages.MessageWindow
import com.archieapps.chatapp.data.messages.MessageWindowState
import com.archieapps.chatapp.data.messages.OlderMessagesSource
import com.archieapps.chatapp.data.messages.RemoteMessage
import com.archieapps.chatapp.data.reactions.RemoteReaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

private const val TENANT = "tenant"
private const val CHAT = "chat"
private const val ME = "me"
private const val OTHER = "other"

abstract class RepositoryTests {
    @get:Rule
    val folder = TemporaryFolder()

    protected abstract fun connect(): SqlConnection

    private val key = generateConversationKey()
    private var now = at("10:30:00")
    private lateinit var connection: SqlConnection
    private lateinit var database: AppDatabase
    private lateinit var data: DataLayer

    @Before
    fun open() {
        connection = connect()
        database = AppDatabase { connection }
        data = DataLayer(database, SecretStore(MemorySecretFile(), FakeMasterKey()), MediaStorage(folder.root)) { now }
    }

    @After
    fun close() = connection.close()

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(20_000) { block() } }

    private fun at(time: String): Long = checkNotNull(parseTimestamp("2026-11-08T${time}Z"))

    private fun chat(
        id: String = CHAT,
        lastAt: String? = null,
        sealed: SealedText? = null,
        type: String = "text",
        updatedAt: String = "08:00:00",
        unread: Int = 0,
    ) = RemoteChat(
        id = id,
        tenantId = TENANT,
        isGroup = true,
        name = id,
        lastMessageCiphertext = sealed?.ciphertext,
        lastMessageIv = sealed?.iv,
        lastMessageType = lastAt?.let { type },
        lastMessageAt = lastAt?.let { "2026-11-08T${it}Z" },
        updatedAt = "2026-11-08T${updatedAt}Z",
        participantIds = listOf(ME, OTHER),
        unreadBy = mapOf(ME to unread),
    )

    private fun remote(
        id: String,
        time: String,
        sealed: SealedText? = null,
        type: String = "text",
        sender: String = OTHER,
        deleted: Boolean = false,
        replyTo: String? = null,
    ) = RemoteMessage(
        id = id,
        senderMemberId = sender,
        type = type,
        createdAt = "2026-11-08T${time}Z",
        ciphertext = sealed?.ciphertext,
        iv = sealed?.iv,
        encVersion = 1.takeIf { sealed != null },
        imageUrl = "https://x/$id.jpg".takeIf { type == "image" && !deleted },
        replyToMessageId = replyTo,
        replyToSenderName = "Mãe".takeIf { replyTo != null },
        replyToType = "text".takeIf { replyTo != null },
        isDeleted = deleted,
        deletedAt = "2026-11-08T12:00:00Z".takeIf { deleted },
    )

    private fun text(id: String, time: String, body: String, sender: String = OTHER) =
        remote(id, time, encryptText(key, body), sender = sender)

    private fun local(id: String, time: String, body: String) =
        Message(id, CHAT, ME, MessageType.TEXT, at(time), body, MessageStatus.SENDING)

    private suspend fun ready(vararg messages: RemoteMessage) {
        data.keys.saveConversationKey(CHAT, key)
        data.chats.saveRemote(chat(), ME)
        data.messages.saveRemote(CHAT, messages.toList())
    }

    private suspend fun preview() = data.chats.chat(CHAT)?.lastMessage
    private suspend fun message(id: String) = checkNotNull(data.messages.message(id))
    private suspend fun raw(id: String, column: String) =
        database.read { first("SELECT $column FROM messages WHERE id = ?", id) { it.textOrNull(column) } }

    private fun mediaFile(name: String): File =
        File(data.media.chatDirectory(MediaKind.IMAGE, CHAT), name).apply { parentFile!!.mkdirs(); writeText("foto") }

    @Test
    fun retriesOpeningAfterAFailure() = test {
        var attempts = 0
        val flaky = AppDatabase { if (attempts++ == 0) throw IOException("disk") else connection }
        assertTrue(runCatching { flaky.read { 1 } }.isFailure)
        assertEquals(1, flaky.read { 1 })
        assertEquals(1, flaky.read { 1 })
        assertEquals(2, attempts)
    }

    @Test
    fun rollsBackFailedWritesWithoutNotifying() = test {
        ready(text("m", "10:00:00", "oi"))
        assertTrue(runCatching { database.write { execute("DELETE FROM messages"); error("stop") } }.isFailure)
        assertEquals("oi", message("m").content)
    }

    @Test
    fun handlesConcurrentReadsAndWrites() = test {
        ready()
        val writers = List(40) { async(Dispatchers.Default) { data.messages.saveRemote(CHAT, listOf(text("m$it", "10:00:00.%03d".format(it), "texto $it"))) } }
        val readers = List(40) { async(Dispatchers.Default) { data.messages.latest(CHAT, 50).size } }
        writers.awaitAll()
        readers.awaitAll()
        assertEquals(40, data.messages.latest(CHAT, 50).size)
        assertEquals("texto 39", preview()?.text)
    }

    @Test
    fun keepsChatOrderStableAndEmptyChatsOutOfTheTop() = test {
        val chats = listOf(
            chat("vazia-a", updatedAt = "07:00:00"),
            chat("vazia-b", updatedAt = "07:00:00"),
            chat("ativa", lastAt = "10:00:00", type = "image"),
        )
        repeat(3) {
            now += 60_000
            data.chats.replaceRemote(TENANT, if (it % 2 == 0) chats else chats.reversed(), ME)
            assertEquals(listOf("ativa", "vazia-a", "vazia-b"), data.chats.chats(TENANT).map { chat -> chat.id })
        }
    }

    @Test
    fun fillsThePreviewWhenTheKeyArrivesLater() = test {
        val sealed = encryptText(key, "Oi! Tudo bem?")
        data.chats.saveRemote(chat(lastAt = "10:00:01", sealed = sealed), ME)
        assertNull(preview()?.text)
        data.messages.saveRemote(CHAT, listOf(remote("m", "10:00:00.900", sealed)))
        assertTrue(message("m").decryptionFailed)
        assertEquals(1, data.messages.undecrypted(CHAT).size)
        data.keys.saveConversationKey(CHAT, key)
        assertEquals(1, data.messages.decryptStored(CHAT))
        assertEquals("Oi! Tudo bem?", message("m").content)
        assertEquals("Oi! Tudo bem?", preview()?.text)
        assertEquals(0, data.messages.undecrypted(CHAT).size)
    }

    @Test
    fun fillsThePreviewEvenBeforeTheMessageIsSynced() = test {
        val sealed = encryptText(key, "Oi")
        data.chats.saveRemote(chat(lastAt = "10:00:00", sealed = sealed), ME)
        data.keys.saveConversationKey(CHAT, key)
        data.messages.decryptStored(CHAT)
        assertEquals("Oi", preview()?.text)
        data.chats.saveRemote(chat(lastAt = "10:00:00", sealed = sealed), ME)
        assertEquals("Oi", preview()?.text)
    }

    @Test
    fun previewFollowsTheNewestSurvivingMessage() = test {
        ready(text("a", "09:00:00", "primeira"), text("b", "10:00:00", "segunda"))
        assertEquals("segunda", preview()?.text)
        data.messages.saveRemote(CHAT, listOf(text("old", "08:00:00", "antiga")))
        assertEquals("segunda", preview()?.text)
        data.messages.delete("b")
        assertEquals("primeira", preview()?.text)
        data.messages.saveRemote(CHAT, listOf(remote("a", "09:00:00", deleted = true), remote("old", "08:00:00", deleted = true)))
        assertNull(preview())
    }

    @Test
    fun olderHistoryDoesNotReplaceANewerServerPreview() = test {
        data.keys.saveConversationKey(CHAT, key)
        data.chats.saveRemote(chat(lastAt = "11:00:00", sealed = encryptText(key, "nova")), ME)
        data.messages.saveRemote(CHAT, listOf(text("a", "09:00:00", "antiga"), text("b", "09:30:00", "apagada")))
        data.messages.saveRemote(CHAT, listOf(remote("b", "09:30:00", deleted = true)))
        assertEquals("nova", preview()?.text)
    }

    @Test
    fun previewSurvivesTheServerCorrectingTheSendTime() = test {
        ready()
        data.messages.insertLocal(local("mine", "10:00:00.500", "minha"))
        assertEquals("minha", preview()?.text)
        data.messages.saveRemote(CHAT, listOf(text("mine", "10:00:00.100", "minha", ME), text("reply", "10:00:00.300", "resposta")))
        assertEquals("resposta", preview()?.text)
    }

    @Test
    fun countsUnreadAndNeverMovesReceiptsBack() = test {
        ready(text("a", "09:00:00", "lida"), text("b", "11:00:00", "nova"), text("c", "11:01:00", "minha", ME))
        data.chats.saveRemote(chat(unread = 3), ME)
        data.chats.markRead(CHAT, OTHER, at("10:00:00"), ME)
        assertEquals(3, data.chats.chat(CHAT)?.unreadCount)
        data.chats.markRead(CHAT, ME, at("10:00:00"), ME)
        data.chats.markRead(CHAT, ME, at("08:00:00"), ME)
        val chat = checkNotNull(data.chats.chat(CHAT))
        assertEquals(1, chat.unreadCount)
        assertEquals(at("10:00:00"), chat.readUpTo[ME])
    }

    @Test
    fun repeatedDataDoesNotNotify() = test {
        val messages = listOf(text("a", "09:00:00", "oi"), remote("d", "09:01:00", deleted = true))
        ready(*messages.toTypedArray())
        data.chats.markRead(CHAT, ME, at("10:00:00"), ME)
        val current = chat().copy(readUpTo = mapOf(ME to "2026-11-08T10:00:00Z"))
        val signals = Channel<Unit>(Channel.UNLIMITED)
        val watching = launch(Dispatchers.Default) { database.changes { true }.collect { signals.send(Unit) } }
        signals.receive()
        data.messages.saveRemote(CHAT, messages)
        data.chats.saveRemote(current, ME)
        data.chats.markRead(CHAT, ME, at("10:00:00"), ME)
        data.messages.updateStatus("a", MessageStatus.SENT)
        assertTrue(signals.tryReceive().isFailure)
        data.messages.saveRemote(CHAT, listOf(text("b", "10:00:00", "nova")))
        signals.receive()
        watching.cancelAndJoin()
    }

    @Test
    fun remoteDeletionErasesContentReplyAndFile() = test {
        ready(text("a", "09:00:00", "segredo"), remote("foto", "09:01:00", type = "image"))
        val file = mediaFile("foto.jpg")
        data.messages.updateImagePath("foto", file.path)
        val quote = ReplySnapshot("a", OTHER, "Mãe", MessageType.TEXT, "segredo")
        data.messages.insertLocal(local("r", "10:00:00", "resposta").copy(replyTo = quote))
        assertEquals("segredo", message("r").replyTo?.preview)
        data.messages.saveRemote(CHAT, listOf(remote("a", "09:00:00", deleted = true), remote("foto", "09:01:00", type = "image", deleted = true)))
        assertTrue(message("a").isDeleted)
        for (column in listOf("body", "search_text", "original_body", "ciphertext", "iv")) assertNull(column, raw("a", column))
        assertNull(raw("r", "reply_preview"))
        assertEquals("Mensagem apagada", message("r").replyTo?.preview)
        assertFalse(file.exists())
        data.messages.saveRemote(CHAT, listOf(text("a", "09:00:00", "segredo")))
        assertTrue(message("a").isDeleted)
        assertNull(raw("a", "body"))
    }

    @Test
    fun localDeletionCanBeUndoneUntilConfirmed() = test {
        ready(text("a", "09:00:00", "oi", ME))
        data.messages.delete("a")
        assertEquals(listOf("a"), data.messages.pendingOps().map { it.id })
        assertNull(preview())
        data.messages.saveRemote(CHAT, listOf(text("a", "09:00:00", "oi", ME)))
        assertTrue(message("a").isDeleted)
        data.messages.abandonOp("a")
        assertEquals("oi", preview()?.text)
        assertFalse(message("a").isDeleted)
        data.messages.delete("a")
        data.messages.confirmOp("a", PendingOp.DELETE)
        assertNull(raw("a", "body"))
        assertTrue(message("a").isDeleted)
        assertEquals(emptyList<Message>(), data.messages.pendingOps())
    }

    @Test
    fun editKeepsTheOriginalUntilTheServerAnswers() = test {
        ready(text("a", "09:00:00", "original", ME))
        data.messages.edit("a", "editada")
        assertEquals("editada", preview()?.text)
        data.messages.saveRemote(CHAT, listOf(text("a", "09:00:00", "original", ME)))
        assertEquals("editada", message("a").content)
        assertEquals(1, data.messages.countOpAttempt("a"))
        assertEquals(2, data.messages.countOpAttempt("a"))
        data.messages.abandonOp("a")
        assertEquals("original", message("a").content)
        assertFalse(message("a").isEdited)
        data.messages.edit("a", "nova")
        data.messages.confirmOp("a", PendingOp.UPDATE)
        assertNull(raw("a", "original_body"))
        assertTrue(message("a").isEdited)
    }

    @Test
    fun remoteDeletionWinsOverAPendingEdit() = test {
        ready(text("a", "09:00:00", "original", ME))
        data.messages.edit("a", "editada")
        data.messages.saveRemote(CHAT, listOf(remote("a", "09:00:00", deleted = true, sender = ME)))
        assertTrue(message("a").isDeleted)
        assertNull(message("a").pendingOp)
        assertNull(raw("a", "body"))
    }

    @Test
    fun queuesUnsentMessagesByType() = test {
        ready()
        data.messages.insertLocal(local("t", "10:00:00", "oi"))
        val audio = Message("a", CHAT, ME, MessageType.AUDIO, at("10:01:00"), status = MessageStatus.FAILED)
        data.messages.insertLocal(audio.copy(audio = AudioAttachment(null, "/x/a.m4a", 2.5)))
        data.messages.insertLocal(audio.copy(id = "sem-arquivo", audio = AudioAttachment(null, null, 1.0)))
        assertEquals(listOf("t"), data.messages.unsent(MessageType.TEXT).map { it.id })
        assertEquals(listOf("a"), data.messages.unsent(MessageType.AUDIO).map { it.id })
        assertEquals(2.5, message("a").audio?.durationSeconds)
        data.messages.edit("t", "corrigida")
        assertEquals("corrigida", message("t").content)
        assertFalse(message("t").isEdited)
        data.messages.delete("t")
        assertEquals(emptyList<Message>(), data.messages.unsent(MessageType.TEXT))
        data.messages.cancelUnsent("t")
        assertNull(raw("t", "body"))
        assertEquals(MessageStatus.SENT, message("t").status)
    }

    @Test
    fun clearedConversationsStayCleared() = test {
        ready(text("a", "09:00:00", "oi"))
        val file = mediaFile("a.jpg")
        val emptied = async(Dispatchers.Default) { data.messages.changes(CHAT).first { data.media.chatSize(CHAT) == 0L } }
        data.messages.clearChat(CHAT)
        emptied.await()
        data.messages.saveRemote(CHAT, listOf(text("a", "09:00:00", "oi"), text("b", "10:31:00", "depois")))
        data.chats.saveRemote(chat(lastAt = "09:00:00", sealed = encryptText(key, "oi")), ME)
        assertEquals(listOf("b"), data.messages.latest(CHAT, 10).map { it.id })
        assertEquals("depois", preview()?.text)
        assertFalse(file.exists())
    }

    @Test
    fun removedConversationsLeaveNothingBehind() = test {
        ready(text("a", "09:00:00", "oi"))
        val file = mediaFile("a.jpg")
        data.reactions.addPending(CHAT, "a", ME, "👍")
        data.messages.saveSyncState(CHAT, at("09:00:00"))
        data.keys.saveShareRecipients(CHAT, ShareRecipients("f", setOf("d1")))
        data.chats.replaceRemote(TENANT, listOf(chat("outra")), ME)
        assertEquals(listOf("outra"), data.chats.chats(TENANT).map { it.id })
        assertNull(data.messages.message("a"))
        assertNull(data.keys.conversationKey(CHAT))
        assertNull(data.keys.shareRecipients(CHAT))
        assertNull(data.messages.syncState(CHAT).historySyncedAt)
        assertEquals(0, data.reactions.pending().size)
        assertFalse(file.exists())
    }

    @Test
    fun keepsTheServerCursorUntouched() = test {
        val cursor = "2026-11-09T10:00:00.123456Z"
        data.messages.saveSyncState(CHAT, 5, cursor, "last")
        data.messages.saveSyncState(CHAT, null)
        val state = data.messages.syncState(CHAT)
        assertEquals(listOf(cursor, "last", 5L), listOf(state.changedAt, state.changedMessageId, state.newestMessageAt))
    }

    @Test
    fun reconcilesReactionsWithoutTouchingPendingOnes() = test {
        ready(text("a", "09:00:00", "oi"))
        data.reactions.replaceRemote(CHAT, listOf(RemoteReaction("a", OTHER, "❤️"), RemoteReaction("a", "gone", "👍")))
        data.reactions.addPending(CHAT, "a", ME, "😂")
        data.reactions.replaceRemote(CHAT, listOf(RemoteReaction("a", OTHER, "🙏"), RemoteReaction("a", ME, "👍")))
        assertEquals(mapOf(OTHER to "🙏", ME to "😂"), data.reactions.reactions(CHAT)["a"]?.associate { it.userId to it.emoji })
        data.reactions.confirmSent(data.reactions.pending().single())
        data.reactions.markRemoving(CHAT, "a", ME)
        assertEquals(listOf(OTHER), data.reactions.reactions(CHAT)["a"]?.map { it.userId })
        data.reactions.confirmRemoved(data.reactions.pending().single())
        assertEquals(0, data.reactions.pending().size)
    }

    @Test
    fun searchesOnlyTheMembersConversations() = test {
        ready(text("a", "09:00:00", "Reunião amanhã"), text("b", "09:01:00", "nada"), remote("c", "09:02:00", deleted = true))
        assertEquals(listOf("a"), data.messages.search(TENANT, ME, "reuniao").map { it.message.id })
        assertEquals(0, data.messages.search(TENANT, "estranho", "reuniao").size)
        assertEquals(0, data.messages.search(TENANT, ME, "reuniao", chatId = "outra").size)
        data.messages.edit("a", "Jantar")
        assertEquals(0, data.messages.search(TENANT, ME, "reuniao").size)
        assertEquals(1, data.messages.search(TENANT, ME, "jantar").size)
    }

    private class FakeOlder(var pages: MutableList<suspend () -> Unit> = mutableListOf(), var more: Boolean = true) : OlderMessagesSource {
        override fun hasOlder(chatId: String) = more
        override suspend fun loadOlder(chatId: String, before: Long, count: Int): Int {
            val page = pages.removeFirstOrNull() ?: return 0
            page()
            return 1
        }
    }

    private suspend fun MessageWindow.await(predicate: (MessageWindowState) -> Boolean) = state.first(predicate)

    @Test
    fun windowKeepsASentMessageWhenTheServerMovesItBack() = test {
        ready()
        data.messages.insertLocal(local("m", "10:00:00.200", "Hello"))
        val window = MessageWindow(CHAT, data.messages, FakeOlder())
        assertTrue(window.await { it.messages.size == 1 }.hasOlder)
        window.loadOlder()
        data.messages.saveRemote(CHAT, listOf(text("m", "10:00:00.100", "Hello", ME)))
        assertEquals(MessageStatus.SENT, window.await { it.messages.isNotEmpty() }.messages.single().status)
    }

    @Test
    fun windowGrowsThroughLocalAndRemoteHistory() = test {
        ready(*Array(120) { text("m%03d".format(it), "09:%02d:%02d".format(it / 60, it % 60), "$it") })
        val older = FakeOlder(mutableListOf({ data.messages.saveRemote(CHAT, listOf(text("remota", "08:00:00", "r"))) }))
        val window = MessageWindow(CHAT, data.messages, older)
        assertEquals("m119", window.await { it.messages.size == 50 }.messages.first().id)
        window.loadOlder()
        window.await { it.messages.size == 100 }
        window.loadOlder()
        window.await { it.messages.size == 120 }
        window.loadOlder()
        older.more = false
        val last = window.await { it.messages.size == 121 }
        assertEquals("remota", last.messages.last().id)
        assertFalse(last.hasOlder)
    }

    @Test
    fun windowRevealsAnOldMessage() = test {
        ready(*Array(120) { text("m%03d".format(it), "09:%02d:%02d".format(it / 60, it % 60), "$it") })
        val window = MessageWindow(CHAT, data.messages, FakeOlder(more = false))
        window.await { it.messages.size == 50 }
        assertTrue(window.reveal("m100"))
        assertEquals(50, window.await { true }.messages.size)
        assertTrue(window.reveal("m020"))
        assertEquals(110, window.await { true }.messages.size)
        assertFalse(window.reveal("nenhuma"))
    }

    @Test
    fun createsOneDeviceKeyEvenUnderConcurrency() = test {
        val keys = List(20) { async(Dispatchers.Default) { data.keys.deviceIdentity() } }.awaitAll()
        assertEquals(1, keys.toSet().size)
        assertEquals(keys.first().publicKey, publicKeyFromPrivate(checkNotNull(data.keys.devicePrivateKey())).toBase64())
        assertEquals(32, keys.first().publicKey.fromBase64().size)
    }

    @Test
    fun logoutErasesEverythingButTheDeviceKey() = test {
        val user = AppUser(ME, TENANT, "Pai", UserRole.ADULT)
        ready(text("a", "09:00:00", "oi"))
        val file = mediaFile("a.jpg")
        data.sessions.save(Session("auth", user, true))
        data.members.replaceMembers(TENANT, listOf(Member(user, "CODE")))
        data.members.replacePendingDevices(TENANT, listOf(PendingDevice("d", "u", "Bia", 1)))
        data.reactions.addPending(CHAT, "a", ME, "👍")
        data.messages.saveSyncState(CHAT, 1)
        data.syncValues.put("event-cursor", "agora")
        data.keys.saveShareRecipients(CHAT, ShareRecipients("f", setOf("d1", "d2")))
        val device = data.keys.deviceIdentity()
        val counts = { database: SqlConnection -> userTables.associateWith { database.first("SELECT COUNT(*) AS n FROM $it") { row -> row.int("n") } } }
        assertTrue(database.read(counts).toString(), database.read(counts).values.all { it == 1 })
        data.wiper.wipe()
        assertTrue(database.read(counts).values.all { it == 0 })
        assertEquals(emptySet<String>(), data.keys.conversationIds())
        assertEquals(device, data.keys.deviceIdentity())
        assertFalse(file.exists())
    }

    @Test
    fun storesSessionsMembersAndKeys() = test {
        val user = AppUser(ME, TENANT, "Pai", UserRole.ADULT, "url", "path")
        data.sessions.save(Session("auth", user, null))
        assertNull(data.sessions.lastApprovedSession())
        data.sessions.updateDeviceApproved("auth", true)
        data.sessions.updatePhoto("auth", null, null)
        assertEquals(Session("auth", user.copy(photoUrl = null, photoPath = null), true), data.sessions.lastApprovedSession())
        data.sessions.delete("auth")
        assertNull(data.sessions.lastSession())
        val members = listOf(Member(user, null), Member(AppUser("k", TENANT, "Ana", UserRole.CHILD), "CODE"))
        data.members.replaceMembers(TENANT, members)
        assertEquals(members, data.members.members(TENANT))
        assertNotNull(data.members.member("k"))
        data.keys.saveConversationKey(CHAT, key)
        assertArrayEquals(key, data.keys.conversationKey(CHAT))
        assertEquals(listOf(null, "oi"), data.keys.decrypt(CHAT, listOf(SealedText("AAAA", "AAAA"), encryptText(key, "oi"))))
    }
}
