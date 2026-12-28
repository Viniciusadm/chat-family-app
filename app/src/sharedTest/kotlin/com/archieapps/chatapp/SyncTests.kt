package com.archieapps.chatapp

import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.app.Endpoints
import com.archieapps.chatapp.core.crypto.AesGcm
import com.archieapps.chatapp.core.crypto.deriveKeyFromPassword
import com.archieapps.chatapp.core.crypto.generateConversationKey
import com.archieapps.chatapp.core.crypto.generateDeviceKeyPair
import com.archieapps.chatapp.core.crypto.randomBytes
import com.archieapps.chatapp.core.crypto.toBase64
import com.archieapps.chatapp.core.crypto.unwrapKeyFromShare
import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.SqlConnection
import com.archieapps.chatapp.core.network.ApiException
import com.archieapps.chatapp.core.realtime.RealtimeTiming
import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.data.AudioAttachment
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.Reaction
import com.archieapps.chatapp.data.keys.BackupState
import com.archieapps.chatapp.data.keys.PasswordAlreadySetException
import com.archieapps.chatapp.data.keys.RestoreResult
import com.archieapps.chatapp.data.keys.UnlockResult
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.push.IncomingPush
import com.archieapps.chatapp.data.push.previewOf
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.session.SignOutReason
import com.archieapps.chatapp.data.sync.RefusedEdit
import com.archieapps.chatapp.data.sync.RetryTiming
import com.archieapps.chatapp.data.sync.SyncTiming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

abstract class SyncTests {
    @get:Rule
    val folder = TemporaryFolder()

    protected abstract fun connect(): SqlConnection

    private val server = FakeServer()
    private val online = MutableStateFlow(true)
    private val secrets = MemorySecretFile()
    private lateinit var connection: SqlConnection
    private lateinit var scope: CoroutineScope
    private lateinit var app: AppContainer
    private var pushToken: String? = "token-1"
    private val savedPhotos = CopyOnWriteArrayList<String>()

    @Before
    fun open() {
        server.start()
        connection = connect()
        launchApp()
    }

    @After
    fun close() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        connection.close()
        server.close()
    }

    private fun launchApp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        app = AppContainer(
            endpoints = Endpoints(server.url, server.realtimeUrl),
            database = AppDatabase { connection },
            secrets = SecretStore(secrets, FakeMasterKey()),
            media = MediaStorage(folder.root),
            online = online,
            foreground = MutableStateFlow(true),
            scope = scope,
            gallery = { savedPhotos.add(it.name) },
            pushTokens = { pushToken },
            realtimeTiming = RealtimeTiming(reconnect = 20, maxReconnect = 100),
            retryTiming = RetryTiming(first = 20, max = 100),
            syncTiming = SyncTiming(approvalPoll = 20),
        )
        app.start()
    }

    private fun restartApp() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        launchApp()
    }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(20_000) { block() } }

    private suspend fun until(what: String, condition: suspend () -> Boolean) {
        repeat(1_000) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("Timed out waiting for $what. Requests: ${server.requests.takeLast(20)}")
    }

    private fun pushOf(id: String, vararg removed: String): IncomingPush {
        val message = checkNotNull(server.messages[id])
        val data = mapOf(
            "tenantId" to checkNotNull(app.session.activeUser()).tenantId,
            "chatId" to SYNC_CHAT,
            "messageId" to id,
            "senderId" to message.getValue("sender_member_id").jsonPrimitive.content,
            "type" to message.getValue("type").jsonPrimitive.content,
        ) + listOf("ciphertext", "iv").mapNotNull { name -> message[name]?.let { name to it.jsonPrimitive.content } }
        return checkNotNull(IncomingPush.from(data - removed.toSet()))
    }

    @Test
    fun thePushTokenIsSentOnceAndAgainWhenItChanges() = test {
        signIn()
        until("the token") { server.pushTokens == listOf("token-1") }
        until("the saved token") { app.data.syncValues.get("push-token") != null }
        restartApp()
        app.session.state.first { it is SessionState.SignedIn }
        pushToken = "token-2"
        app.pushRegistration.renew()
        until("the new token") { server.pushTokens == listOf("token-1", "token-2") }
    }

    @Test
    fun thePushTokenIsSentAgainAfterSigningOutAndIn() = test {
        signIn()
        until("the saved token") { app.data.syncValues.get("push-token") != null }
        app.session.logout()
        signIn()
        until("the second registration") { server.pushTokens == listOf("token-1", "token-1") }
    }

    @Test
    fun aPushShowsTheDecryptedTextWithoutTheNetwork() = test {
        signIn()
        val id = server.receiveText("oi, tudo bem?")
        val push = pushOf(id)
        server.intercept = { _, _ -> MockResponse.Builder().code(503).build() }
        val preview = checkNotNull(app.pushPreviews.preview(push))
        assertEquals("oi, tudo bem?", preview.body)
        assertEquals("Família", preview.sender)
        assertEquals(SYNC_CHAT to id, preview.chatId to preview.messageId)
    }

    @Test
    fun aPushWithoutTheTextLooksTheMessageUp() = test {
        signIn()
        val id = server.receiveText("texto longo")
        assertEquals("texto longo", app.pushPreviews.preview(pushOf(id, "ciphertext", "iv"))?.body)
        server.intercept = { _, _ -> MockResponse.Builder().code(503).build() }
        assertEquals("Nova mensagem", app.pushPreviews.preview(pushOf(id, "ciphertext", "iv"))?.body)
        assertEquals("Imagem", app.pushPreviews.preview(pushOf(server.receiveImage()))?.body)
    }

    @Test
    fun aPushForAConversationWithoutAKeyFetchesTheKeyFirst() = test {
        signIn()
        app.data.keys.removeConversationKeys(listOf(SYNC_CHAT))
        assertEquals("primeira", app.pushPreviews.preview(pushOf(server.receiveText("primeira")))?.body)
    }

    @Test
    fun aPushFromAnotherFamilyOrAfterSigningOutIsIgnored() = test {
        signIn()
        val push = pushOf(server.receiveText("segredo"))
        assertNull(app.pushPreviews.preview(push.copy(tenantId = "outra")))
        assertNull(app.pushPreviews.preview(push.copy(senderId = SYNC_ME)))
        app.session.logout()
        assertNull(app.pushPreviews.preview(push))
    }

    @Test
    fun longPreviewsAreCutWithoutSplittingAnEmoji() {
        assertEquals("a".repeat(120), previewOf("a".repeat(120)))
        assertEquals("a".repeat(120) + "...", previewOf("a".repeat(121)))
        assertEquals("a".repeat(119) + "...", previewOf("a".repeat(119) + "😀fim"))
    }

    private suspend fun signIn() {
        app.session.state.first { it is SessionState.SignedOut }
        server.shareKeyWith(app.data.keys.deviceIdentity().publicKey)
        app.session.login("pai@exemplo.com", "senha")
        until("the first sync") { server.sockets.isNotEmpty() && app.data.messages.syncState(SYNC_CHAT).historySyncedAt != null }
    }

    private suspend fun stored(id: String): Message? = app.data.messages.message(id)
    private fun signedOut() = app.session.state.value as? SessionState.SignedOut
    private fun signedIn() = app.session.state.value as? SessionState.SignedIn

    private fun text(body: String) =
        Message(UUID.randomUUID().toString(), SYNC_CHAT, SYNC_ME, MessageType.TEXT, System.currentTimeMillis(), body)

    private fun photo(): Message {
        val id = UUID.randomUUID().toString()
        val file = File(app.data.media.chatDirectory(MediaKind.IMAGE, SYNC_CHAT), "$id.jpg")
        file.parentFile!!.mkdirs()
        file.writeBytes(randomBytes(400_000))
        val image = ImageAttachment(null, file.path, file.path, 100, 80, file.length())
        return Message(id, SYNC_CHAT, SYNC_ME, MessageType.IMAGE, System.currentTimeMillis(), image = image)
    }

    private fun failing(method: String, suffix: String, times: Int = Int.MAX_VALUE, response: () -> MockResponse): AtomicInteger {
        val hits = AtomicInteger()
        server.intercept = { called, path ->
            if (called == method && path.endsWith(suffix) && hits.incrementAndGet() <= times) response() else null
        }
        return hits
    }

    @Test
    fun uploadInterruptedHalfwayIsNeverShownAsSent() = test {
        signIn()
        val message = photo()
        val hits = failing("POST", "/image") {
            MockResponse.Builder().onRequestBody(SocketEffect.CloseSocket()).build()
        }
        app.outbox.send(message)
        until("a failed upload") { hits.get() >= 2 && stored(message.id)?.status == MessageStatus.FAILED }
        app.chatSync.sync(SYNC_CHAT)
        assertNotNull(server.messages[message.id])
        assertTrue(stored(message.id)?.status != MessageStatus.SENT)
        assertNull(stored(message.id)?.image?.remoteUrl)
        server.intercept = { _, _ -> null }
        until("the upload to finish") { stored(message.id)?.status == MessageStatus.SENT }
        assertNotNull(stored(message.id)?.image?.remoteUrl)
        assertTrue(File(checkNotNull(stored(message.id)?.image?.localPath)).exists())
        assertEquals(1, server.messages.size)
    }

    @Test
    fun aSlowPhotoDoesNotHoldBackText() = test {
        signIn()
        val message = photo()
        failing("POST", "/image") { MockResponse.Builder().headersDelay(10, TimeUnit.SECONDS).build() }
        app.outbox.send(message)
        until("the upload to start") { server.requests.any { it.endsWith("/image") } }
        val reply = text("chegou antes")
        app.outbox.send(reply)
        until("the text") { stored(reply.id)?.status == MessageStatus.SENT }
        assertEquals(MessageStatus.SENDING, stored(message.id)?.status)
    }

    @Test
    fun revokedSessionSignsOutAndDoesNotReopenOffline() = test {
        signIn()
        server.receiveText("segredo")
        until("the message") { app.data.messages.latest(SYNC_CHAT, 1).isNotEmpty() }
        server.deactivation = "admin_removed"
        server.dropSockets()
        until("the sign out") { signedOut() != null }
        assertEquals(SignOutReason.SESSION_ENDED, signedOut()?.reason)
        assertNull(app.data.sessions.lastSession())
        assertTrue(app.data.messages.latest(SYNC_CHAT, 1).isEmpty())
        assertNull(app.data.keys.conversationKey(SYNC_CHAT))
        online.value = false
        restartApp()
        until("the restart") { signedOut() != null }
    }

    @Test
    fun rejectedRefreshSignsOutOnce() = test {
        signIn()
        server.accessToken = "outro"
        server.sessionValid = false
        val failures = List(8) { async { runCatching { app.chatSync.sync(SYNC_CHAT) }.exceptionOrNull() } }.awaitAll()
        assertTrue(failures.all { (it as? ApiException)?.status == 401 })
        until("the sign out") { signedOut() != null }
        assertEquals(1, server.count("POST auth/refresh"))
    }

    @Test
    fun explainsADeletedAccount() = test {
        signIn()
        server.deleted = true
        server.sessionValid = false
        server.dropSockets()
        until("the sign out") { signedOut() != null }
        assertEquals(SignOutReason.ACCOUNT_DELETED, signedOut()?.reason)
    }

    @Test
    fun unavailableServerNeverSignsOut() = test {
        signIn()
        server.accessToken = "outro"
        val hits = failing("POST", "auth/refresh", times = 3) { FakeServer.error(503, "indisponível") }
        server.dropSockets()
        until("the recovery") { hits.get() > 3 && server.sockets.isNotEmpty() }
        assertNotNull(signedIn())
    }

    @Test
    fun concurrentRequestsShareOneRefresh() = test {
        signIn()
        server.accessToken = "outro"
        val before = server.count("POST auth/refresh")
        List(8) { index -> async { app.chatSync.loadOlder("$SYNC_CHAT$index", 1, 1) } }.awaitAll()
        app.chatSync.sync(SYNC_CHAT)
        assertEquals(before + 1, server.count("POST auth/refresh"))
        assertNotNull(signedIn())
    }

    @Test
    fun opensOfflineAndSyncsWhenTheNetworkReturns() = test {
        signIn()
        online.value = false
        until("the disconnection") { server.sockets.isEmpty() }
        restartApp()
        server.requests.clear()
        until("the local session") { signedIn() != null }
        assertFalse(checkNotNull(signedIn()).verified)
        val queued = text("escrita sem rede")
        app.outbox.send(queued)
        val missed = server.receiveText("chegou enquanto isso")
        delay(150)
        assertEquals(emptyList<String>(), server.requests.toList())
        assertEquals(MessageStatus.SENDING, stored(queued.id)?.status)
        online.value = true
        until("the missed message") { stored(missed)?.content == "chegou enquanto isso" }
        until("the queued message") { stored(queued.id)?.status == MessageStatus.SENT }
        until("the verified session") { signedIn()?.verified == true }
        assertEquals("escrita sem rede", server.textOf(queued.id))
        val live = server.receiveText("em tempo real")
        until("a live message") { stored(live)?.content == "em tempo real" }
    }

    @Test
    fun showsTheLocalSessionWithoutWaitingForTheServer() = test {
        signIn()
        server.intercept = { _, _ -> MockResponse.Builder().headersDelay(10, TimeUnit.SECONDS).build() }
        restartApp()
        withTimeout(2_000) { app.session.state.first { it is SessionState.SignedIn } }
        assertFalse(checkNotNull(signedIn()).verified)
    }

    @Test
    fun invalidDeviceKeyDoesNotBlockTheOthers() = test {
        server.recipients.clear()
        server.recipients["broken"] = "não é base64"
        server.recipients["short"] = byteArrayOf(1, 2, 3).toBase64()
        server.recipients["missing"] = null
        server.recipients["other-device"] = server.otherDevice.publicKey.toBase64()
        signIn()
        val message = text("oi")
        app.outbox.send(message)
        until("the message") { stored(message.id)?.status == MessageStatus.SENT }
        assertArrayEquals(server.key, server.keySharedWithOther())
        assertEquals(setOf("other-device"), server.shares.keys.toSet())
    }

    @Test
    fun failedKeyDeliveryIsRetriedWithoutBlockingTheMessage() = test {
        signIn()
        failing("PUT", "/key-shares", times = 1) { FakeServer.error(500, "falha") }
        val first = text("um")
        app.outbox.send(first)
        until("the message") { stored(first.id)?.status == MessageStatus.SENT }
        assertTrue(server.shares.isEmpty())
        server.dropSockets()
        until("the key") { server.shares.isNotEmpty() }
        assertArrayEquals(server.key, server.keySharedWithOther())
    }

    @Test
    fun editMadeWhileTheTextIsBeingSentIsNotLost() = test {
        signIn()
        val message = text("primeira")
        failing("POST", "/messages", times = 1) { FakeServer.error(500, "falha") }
        app.outbox.send(message)
        app.outbox.edit(message.id, "corrigida")
        until("the edited text") {
            stored(message.id)?.let { it.status == MessageStatus.SENT && it.pendingOp == null } == true &&
                server.textOf(message.id) == "corrigida"
        }
        assertEquals("corrigida", stored(message.id)?.content)
    }

    @Test
    fun editAfterALostResponseReachesTheServer() = test {
        signIn()
        val message = text("primeira")
        failing("POST", "/messages") {
            if (message.id !in server.messages) {
                val sealed = checkNotNull(runBlocking { app.data.messages.sealed(message.id) })
                server.receiveText("primeira", message.id)
                server.messages.computeIfPresent(message.id) { _, stored ->
                    JsonObject(
                        stored + mapOf(
                            "sender_member_id" to JsonPrimitive(SYNC_ME),
                            "ciphertext" to JsonPrimitive(sealed.ciphertext),
                            "iv" to JsonPrimitive(sealed.iv),
                        ),
                    )
                }
            }
            MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        }
        app.outbox.send(message)
        until("the first attempt") { message.id in server.messages }
        app.outbox.edit(message.id, "corrigida")
        server.intercept = { _, _ -> null }
        until("the edited text") { server.textOf(message.id) == "corrigida" }
        until("the confirmation") { stored(message.id)?.pendingOp == null }
        assertEquals("corrigida", stored(message.id)?.content)
    }

    @Test
    fun deletingAPhotoMidUploadRemovesItFromTheServer() = test {
        signIn()
        val message = photo()
        failing("POST", "/image") { MockResponse.Builder().onRequestBody(SocketEffect.CloseSocket()).build() }
        app.outbox.send(message)
        until("the message on the server") { message.id in server.messages }
        app.outbox.delete(message.id)
        until("the remote deletion") { server.messages[message.id].toString().contains("\"is_deleted\":true") }
        until("the local settlement") { stored(message.id)?.pendingOp == null }
        assertTrue(checkNotNull(stored(message.id)).isDeleted)
    }

    @Test
    fun deletingAnUnsentMessageSettlesLocally() = test {
        signIn()
        online.value = false
        val message = text("nunca saiu")
        app.outbox.send(message)
        app.outbox.delete(message.id)
        online.value = true
        until("the settlement") { stored(message.id)?.let { it.isDeleted && it.pendingOp == null } == true }
        assertNull(server.messages[message.id])
    }

    @Test
    fun refusedEditIsUndoneAndRefusedSendStops() = test {
        signIn()
        val message = text("original")
        app.outbox.send(message)
        until("the message") { stored(message.id)?.status == MessageStatus.SENT }
        failing("PATCH", message.id) { FakeServer.error(403, "forbidden") }
        val refused = async(start = CoroutineStart.UNDISPATCHED) { app.outbox.refusedEdits.first() }
        app.outbox.edit(message.id, "tarde demais")
        until("the undone edit") { stored(message.id)?.pendingOp == null }
        assertEquals("original", stored(message.id)?.content)
        assertEquals(RefusedEdit(SYNC_CHAT, "tarde demais"), refused.await())
        val hits = failing("POST", "/messages") { FakeServer.error(403, "child_muted") }
        val muted = text("silenciada")
        app.outbox.send(muted)
        until("the failure") { stored(muted.id)?.status == MessageStatus.FAILED }
        repeat(5) { app.outbox.wake() }
        delay(200)
        assertEquals(1, hits.get())
        server.intercept = { _, _ -> null }
        app.outbox.retry(muted.id)
        until("the retry") { stored(muted.id)?.status == MessageStatus.SENT }
    }

    @Test
    fun mutingAChildShowsAtOnceAndSurvivesARestart() = test {
        signIn()
        val scopes = { app.sync.childMutes.value.map { it.childId to it.scope }.toSet() }
        app.sync.mute("crianca", MuteScope.DIRECT)
        app.sync.mute("crianca", MuteScope.ALL)
        app.sync.mute("crianca", MuteScope.ALL)
        assertEquals(2, app.sync.childMutes.value.size)
        app.sync.unmute("crianca", MuteScope.DIRECT)
        assertEquals(setOf("crianca" to MuteScope.ALL), scopes())
        restartApp()
        until("the mutes") { scopes() == setOf("crianca" to MuteScope.ALL) }
        failing("DELETE", "/mute") { FakeServer.error(500, "falha") }
        assertTrue(runCatching { app.sync.unmute("crianca", MuteScope.ALL) }.isFailure)
        assertEquals(1, app.sync.childMutes.value.size)
    }

    @Test
    fun readReceiptsSurviveARestartAndStopWhenRefused() = test {
        signIn()
        server.unread = 1
        val id = server.receiveText("leia")
        until("the message") { stored(id) != null && app.data.chats.chat(SYNC_CHAT)?.unreadCount == 1 }
        online.value = false
        app.outbox.read(SYNC_CHAT, SYNC_ME, checkNotNull(stored(id)).createdAt)
        assertEquals(0, app.data.chats.chat(SYNC_CHAT)?.unreadCount)
        restartApp()
        val hits = failing("POST", "/read", times = 2) { FakeServer.error(503, "indisponível") }
        online.value = true
        until("the receipt") { server.readUpTo != null }
        assertEquals(3, hits.get())
        until("the end of the queue") { app.data.chats.pendingReads().isEmpty() }
        assertEquals(0, app.data.chats.chat(SYNC_CHAT)?.unreadCount)
        val refused = failing("POST", "/read") { FakeServer.error(403, "forbidden") }
        app.outbox.read(SYNC_CHAT, SYNC_ME, checkNotNull(stored(id)).createdAt + 1_000)
        until("the refusal") { app.data.chats.pendingReads().isEmpty() }
        delay(100)
        assertEquals(1, refused.get())
    }

    @Test
    fun resumesALongHistoryFromTheLastSavedPage() = test {
        repeat(250) { server.receiveText("mensagem $it") }
        val shared = server.tick()
        repeat(5) { server.receiveText("mesmo instante $it", at = shared) }
        val pages = AtomicInteger()
        server.intercept = { method, path ->
            if (method == "GET" && path.endsWith("/messages") && pages.incrementAndGet() == 4) FakeServer.error(500, "falha") else null
        }
        app.session.state.first { it is SessionState.SignedOut }
        server.shareKeyWith(app.data.keys.deviceIdentity().publicKey)
        app.session.login("pai@exemplo.com", "senha")
        until("the whole history") { app.data.messages.syncState(SYNC_CHAT).historySyncedAt != null }
        assertEquals(255, app.data.messages.latest(SYNC_CHAT, 1_000).size)
        assertTrue(pages.get() < 8)
        until("the connection") { server.sockets.isNotEmpty() }
        delay(200)
        val requests = pages.get()
        app.chatSync.sync(SYNC_CHAT)
        assertEquals(requests + 1, pages.get())
    }

    @Test
    fun keepsTheCursorWhenAnEventCannotBeApplied() = test {
        signIn()
        val id = server.receiveText("antes")
        until("the message") { stored(id) != null }
        val cursor = checkNotNull(server.events.last()["occurred_at"]).jsonPrimitive.content
        until("the cursor") { app.sync.cursor.load() == cursor }
        val hits = failing("GET", "/messages", times = 3) { FakeServer.error(500, "falha") }
        server.edit(id, "depois")
        until("a failed attempt") { hits.get() >= 1 }
        if (hits.get() < 3) assertEquals(cursor, app.sync.cursor.load())
        until("the edit") { stored(id)?.content == "depois" }
        until("the new cursor") { app.sync.cursor.load() != cursor }
    }

    @Test
    fun aSingleBrokenEventDoesNotBlockTheOthersForever() = test {
        signIn()
        server.receiveText("antes")
        val cursor = checkNotNull(server.events.last()["occurred_at"]).jsonPrimitive.content
        until("the cursor") { app.sync.cursor.load() == cursor }
        val hits = failing("GET", "/messages") { FakeServer.error(500, "falha") }
        server.edit(server.receiveText("quebrada"), "quebrada")
        until("the event to be skipped") { app.sync.cursor.load() != cursor }
        assertTrue(hits.get() >= 5)
    }

    @Test
    fun appliesRemoteChangesAndForgetsLostConversations() = test {
        signIn()
        val id = server.receiveText("olá")
        until("the message") { stored(id)?.content == "olá" }
        until("the preview") { app.data.chats.chat(SYNC_CHAT)?.lastMessage?.text == "olá" }
        val following = launch(Dispatchers.Default) { app.sync.follow(SYNC_CHAT) }
        app.outbox.react(SYNC_CHAT, id, SYNC_ME, "👍")
        until("the reaction") { server.reactions[id] == "👍" }
        until("the confirmed reaction") { app.data.reactions.pending().isEmpty() }
        server.reactions[id] = "🎉"
        server.emit("reaction.updated", SYNC_CHAT, id)
        until("the remote reaction") { app.data.reactions.reactions(SYNC_CHAT)[id] == listOf(Reaction(SYNC_ME, "🎉")) }
        following.cancelAndJoin()
        server.chats.clear()
        server.emit("chat.updated", null, SYNC_CHAT)
        until("the removal") { app.data.chats.chat(SYNC_CHAT) == null }
        assertNull(stored(id))
    }

    @Test
    fun aSlowAnswerDoesNotBringOldReactionsBack() = test {
        signIn()
        val id = server.receiveText("olá")
        until("the message") { stored(id)?.content == "olá" }
        val hits = failing("GET", "/reactions", times = 1) {
            MockResponse.Builder().addHeader("Content-Type", "application/json").body("[]").headersDelay(400, TimeUnit.MILLISECONDS).build()
        }
        val following = launch(Dispatchers.Default) { app.sync.follow(SYNC_CHAT) }
        until("the slow request") { hits.get() == 1 }
        server.reactions[id] = "🎉"
        server.emit("reaction.updated", SYNC_CHAT, id)
        until("the reaction") { app.data.reactions.reactions(SYNC_CHAT)[id] == listOf(Reaction(SYNC_ME, "🎉")) }
        delay(600)
        assertEquals(listOf(Reaction(SYNC_ME, "🎉")), app.data.reactions.reactions(SYNC_CHAT)[id])
        following.cancelAndJoin()
    }

    @Test
    fun decryptsWhenTheKeyArrivesLater() = test {
        app.session.state.first { it is SessionState.SignedOut }
        val id = server.receiveText("sem chave ainda")
        app.session.login("pai@exemplo.com", "senha")
        until("the locked message") { stored(id)?.decryptionFailed == true }
        server.shareKeyWith(app.data.keys.deviceIdentity().publicKey)
        server.emit("key_share.updated", null, app.session.deviceId())
        until("the decrypted message") { stored(id)?.content == "sem chave ainda" }
    }

    @Test
    fun aRefusedKeyLookupDoesNotEraseTheConversation() = test {
        signIn()
        val id = server.receiveText("continua aqui")
        until("the message") { stored(id)?.content == "continua aqui" }
        app.keyExchange.invalidateShares()
        server.receiveText("outra chave", withKey = generateConversationKey())
        failing("GET", "/key-shares") { FakeServer.error(403, "forbidden") }
        app.chatSync.sync(SYNC_CHAT)
        assertEquals("continua aqui", stored(id)?.content)
        assertNotNull(app.data.chats.chat(SYNC_CHAT))
    }

    @Test
    fun replacesAWrongKeyOnlyWhenTheNewOneWorks() = test {
        app.session.state.first { it is SessionState.SignedOut }
        val wrong = generateConversationKey()
        app.data.keys.saveConversationKey(SYNC_CHAT, wrong)
        server.shareKeyWith(app.data.keys.deviceIdentity().publicKey)
        val id = server.receiveText("oi")
        app.session.login("pai@exemplo.com", "senha")
        until("the repaired key") { stored(id)?.content == "oi" }
        assertArrayEquals(server.key, app.data.keys.conversationKey(SYNC_CHAT))
    }

    @Test
    fun childWaitsForApprovalAndNeverCreatesAKey() = test {
        server.role = "child"
        server.approved = false
        app.session.state.first { it is SessionState.SignedOut }
        app.session.childLogin("123456")
        assertEquals(false, signedIn()?.session?.deviceApproved)
        delay(100)
        assertEquals(0, server.count("GET chats"))
        server.approved = true
        until("the approval") { signedIn()?.session?.deviceApproved == true && server.sockets.isNotEmpty() }
        val message = text("oi")
        app.outbox.send(message)
        until("the failure") { stored(message.id)?.status == MessageStatus.FAILED }
        assertEquals(0, server.count("POST chats/$SYNC_CHAT/key-claim"))
        server.shareKeyWith(app.data.keys.deviceIdentity().publicKey)
        server.emit("key_share.updated", null, app.session.deviceId())
        until("the message") { stored(message.id)?.status == MessageStatus.SENT }
        assertEquals("oi", server.textOf(message.id))
    }

    @Test
    fun adultCreatesAndSharesTheFirstKey() = test {
        app.session.state.first { it is SessionState.SignedOut }
        app.session.login("pai@exemplo.com", "senha")
        val message = text("primeira da conversa")
        app.outbox.send(message)
        until("the message") { stored(message.id)?.status == MessageStatus.SENT }
        assertEquals("primeira da conversa", server.textOf(message.id, checkNotNull(server.keySharedWithOther())))
    }

    @Test
    fun downloadsMediaFromTheApiWithTheSessionToken() = test {
        signIn()
        val ids = List(12) { server.receiveImage() }
        until("the downloads") { ids.all { stored(it)?.image?.localPath != null } }
        val path = checkNotNull(stored(ids.first())?.image?.localPath)
        assertEquals("conteúdo de static/fotos/${ids.first()}.jpg", File(path).readText())
        File(path).delete()
        assertEquals(path, app.downloads.ensure(checkNotNull(stored(ids.first()))))
        assertTrue(File(path).exists())
        assertFalse(checkNotNull(File(path).parentFile?.list()).any { it.endsWith(".part") })
    }

    private fun measuringOverlap(suffix: String): AtomicInteger {
        val running = AtomicInteger()
        val highest = AtomicInteger()
        server.intercept = { method, path ->
            if (method == "GET" && path.endsWith(suffix)) {
                val now = running.incrementAndGet()
                highest.updateAndGet { maxOf(it, now) }
                Thread.sleep(60)
                running.decrementAndGet()
            }
            null
        }
        return highest
    }

    @Test
    fun syncsAtMostThreeConversationsAtOnce() = test {
        val others = List(11) { UUID.randomUUID().toString() }
        server.chats.addAll(others)
        val highest = measuringOverlap("/messages")
        signIn()
        until("every conversation") { others.all { app.data.messages.syncState(it).historySyncedAt != null } }
        assertEquals(3, highest.get())
    }

    @Test
    fun downloadsAtMostFourFilesAtOnce() = test {
        signIn()
        val highest = measuringOverlap(".jpg")
        val ids = List(16) { server.receiveImage() }
        until("the downloads") { ids.all { stored(it)?.image?.localPath != null } }
        assertEquals(4, highest.get())
    }

    @Test
    fun failedDownloadsComeBackAfterReconnecting() = test {
        signIn()
        val hits = failing("GET", ".jpg", times = 1) { MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() }
        val refused = AtomicInteger()
        val id = server.receiveImage()
        until("the failed download") { hits.get() >= 1 }
        delay(100)
        server.dropSockets()
        until("the download") { stored(id)?.image?.localPath != null }
        failing("GET", ".jpg") { refused.incrementAndGet(); FakeServer.error(404, "media not found") }
        val gone = server.receiveImage()
        until("the refused download") { refused.get() == 1 }
        server.dropSockets()
        until("the reconnection") { server.sockets.isNotEmpty() }
        delay(100)
        assertEquals(1, refused.get())
        assertNull(stored(gone)?.image?.localPath)
    }

    @Test
    fun onlyPhotosReceivedAfterTheFirstSyncGoToTheGallery() = test {
        val old = server.receiveImage()
        signIn()
        until("the old photo") { stored(old)?.image?.localPath != null }
        val hits = failing("GET", ".jpg", times = 1) { MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() }
        val received = server.receiveImage()
        until("the failed download") { hits.get() >= 1 }
        delay(100)
        server.dropSockets()
        until("the gallery") { savedPhotos.isNotEmpty() }
        val sent = photo()
        app.outbox.send(sent)
        until("the upload") { stored(sent.id)?.image?.remoteUrl != null }
        delay(100)
        assertEquals(listOf("$received.jpg"), savedPhotos.toList())
    }

    @Test
    fun logoutClearsEverythingButKeepsTheDevice() = test {
        signIn()
        val id = server.receiveText("oi")
        until("the message") { stored(id) != null }
        val device = app.session.deviceId()
        app.session.logout()
        assertEquals(SessionState.SignedOut(null), app.session.state.value)
        assertNull(stored(id))
        assertNull(app.sync.cursor.load())
        assertEquals(1, server.count("POST auth/logout"))
        assertEquals(device, app.data.keys.deviceIdentity().id)
        assertFalse(secrets.names().any { "session-tokens" in it })
        signIn()
        until("the message again") { stored(id)?.content == "oi" }
    }

    @Test
    fun audioWithoutItsFileFailsOnceAndLoginErrorsReachTheScreen() = test {
        app.session.state.first { it is SessionState.SignedOut }
        failing("POST", "auth/login", times = 1) { FakeServer.error(409, "device public_key is immutable once set") }
        val error = assertThrows(ApiException::class.java) { runBlocking { app.session.login("a", "b") } }
        assertEquals("device public_key is immutable once set", error.message)
        signIn()
        val audio = Message("audio", SYNC_CHAT, SYNC_ME, MessageType.AUDIO, 1, audio = AudioAttachment(null, "/nada.m4a", 2.0))
        app.outbox.send(audio)
        until("the failure") { stored("audio")?.status == MessageStatus.FAILED }
        assertFalse("audio" in server.messages)
        assertEquals(0, server.count("POST chats/$SYNC_CHAT/messages/audio/audio"))
    }

    private fun backedUpKey(password: String, chatId: String = SYNC_CHAT): ByteArray? {
        val settings = checkNotNull(server.passwordSettings)
        val masterKey = deriveKeyFromPassword(password, settings.getValue("password_salt").jsonPrimitive.content)
        val sealed = server.keyBackups[chatId] ?: return null
        return try {
            AesGcm(masterKey).open(sealed)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    @Test
    fun keyBackupRestoresTheConversationOnAnotherPhone() = test {
        signIn()
        app.keyBackup.create(PASSWORD)
        assertArrayEquals(server.key, backedUpKey(PASSWORD))
        assertThrows(PasswordAlreadySetException::class.java) { runBlocking { app.keyBackup.create(PASSWORD) } }
        app.session.logout()
        assertEquals(BackupState(), app.keyBackup.state.value)

        server.shareForMe = null
        val id = server.receiveText("mensagem antiga")
        app.session.login("pai@exemplo.com", "senha")
        until("the restore offer") { app.keyBackup.state.value.needsRestore }
        until("the message") { stored(id) != null }
        assertTrue(checkNotNull(stored(id)).decryptionFailed)
        assertEquals(RestoreResult.WrongPassword, app.keyBackup.restore("Outra-senha-1"))
        assertTrue(app.keyBackup.state.value.needsRestore)
        assertEquals(RestoreResult.Restored(unreadable = 0), app.keyBackup.restore(PASSWORD))
        assertEquals("mensagem antiga", stored(id)?.content)
        assertEquals(BackupState(hasPassword = true, unlocked = true), app.keyBackup.state.value)
    }

    @Test
    fun newKeysAreBackedUpOnlyWhileUnlocked() = test {
        server.chats.clear()
        app.session.state.first { it is SessionState.SignedOut }
        app.session.login("pai@exemplo.com", "senha")
        app.keyBackup.create(PASSWORD)
        app.keyBackup.lock()
        server.chats.add(SYNC_CHAT)
        app.keyExchange.prepare(SYNC_CHAT, canCreate = true)
        app.keyBackup.awaitIdle()
        assertTrue(server.keyBackups.isEmpty())
        assertEquals(UnlockResult.WRONG_PASSWORD, app.keyBackup.unlock("Outra-senha-1"))
        assertFalse(app.keyBackup.state.value.unlocked)
        assertEquals(UnlockResult.DONE, app.keyBackup.unlock(PASSWORD))
        until("the missing key") { server.keyBackups.containsKey(SYNC_CHAT) }
        val second = "00000000-0000-0000-0000-0000000000c2"
        server.chats.add(second)
        app.keyExchange.prepare(second, canCreate = true)
        until("the new key") { server.keyBackups.containsKey(second) }
        assertArrayEquals(app.data.keys.conversationKey(second), backedUpKey(PASSWORD, second))
    }

    @Test
    fun failedPasswordChangeKeepsTheOldPasswordWorking() = test {
        signIn()
        app.keyBackup.create(PASSWORD)
        assertEquals(UnlockResult.WRONG_PASSWORD, app.keyBackup.change("Outra-senha-1", NEW_PASSWORD))
        val before = server.passwordSettings
        failing("PUT", "crypto/password-settings") { FakeServer.error(500, "falha") }
        assertThrows(ApiException::class.java) { runBlocking { app.keyBackup.change(PASSWORD, NEW_PASSWORD) } }
        assertEquals(before, server.passwordSettings)
        assertArrayEquals(server.key, backedUpKey(PASSWORD))
        assertNull(app.keyBackup.state.value.progress)
        server.intercept = { _, _ -> null }
        assertEquals(UnlockResult.DONE, app.keyBackup.change(PASSWORD, NEW_PASSWORD))
        assertArrayEquals(server.key, backedUpKey(NEW_PASSWORD))
        app.keyBackup.disable()
        assertTrue(server.keyBackups.isEmpty())
        assertNull(server.passwordSettings)
    }

    private companion object {
        const val PASSWORD = "Senha-forte-1"
        const val NEW_PASSWORD = "Senha-nova-2"
    }

    @Test
    fun approvingADeviceHandsOverTheKeysBeforeAnyMessage() = test {
        signIn()
        val device = generateDeviceKeyPair()
        server.waitingDevices["new-device"] = device.publicKey.toBase64()
        server.emit("device.updated", null, "new-device")
        until("the pending device") { app.data.members.pendingDevices(TENANT_ID).map { it.ownerName } == listOf("Bia") }
        assertNull(server.shares["new-device"])
        app.administration.approve(app.data.members.pendingDevices(TENANT_ID).single())
        assertArrayEquals(server.key, unwrapKeyFromShare(device.privateKey, checkNotNull(server.shares["new-device"])))
        assertTrue(app.data.members.pendingDevices(TENANT_ID).isEmpty())
    }

    @Test
    fun aRefusedDeviceLeavesTheListWithoutKeys() = test {
        signIn()
        server.waitingDevices["new-device"] = generateDeviceKeyPair().publicKey.toBase64()
        app.sync.refreshFamily()
        app.administration.refuse(app.data.members.pendingDevices(TENANT_ID).single().id)
        assertTrue(app.data.members.pendingDevices(TENANT_ID).isEmpty())
        assertNull(server.shares["new-device"])
    }

    @Test
    fun childrenNeverAskForPendingDevices() = test {
        server.role = "child"
        signIn()
        server.emit("device.updated", null, "new-device")
        val id = server.receiveText("depois")
        until("the message") { stored(id)?.content == "depois" }
        assertEquals(0, server.count("GET admin/devices/pending"))
    }
}

private const val TENANT_ID = "00000000-0000-0000-0000-000000000001"
