package com.archieapps.chatapp

import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.WrappedKey
import com.archieapps.chatapp.core.crypto.decryptText
import com.archieapps.chatapp.core.crypto.encryptText
import com.archieapps.chatapp.core.crypto.generateConversationKey
import com.archieapps.chatapp.core.crypto.generateDeviceKeyPair
import com.archieapps.chatapp.core.crypto.toBase64
import com.archieapps.chatapp.core.crypto.unwrapKeyFromShare
import com.archieapps.chatapp.core.crypto.wrapKeyForDevice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

private const val TENANT = "00000000-0000-0000-0000-000000000001"
const val SYNC_CHAT = "00000000-0000-0000-0000-0000000000c1"
const val SYNC_ME = "00000000-0000-0000-0000-0000000000a1"
private const val OTHER = "00000000-0000-0000-0000-0000000000a2"
private const val AUTH_USER = "00000000-0000-0000-0000-0000000000b1"

class FakeServer : AutoCloseable {
    val key = generateConversationKey()
    val otherDevice = generateDeviceKeyPair()
    val recipients = LinkedHashMap<String, String?>().apply { put("other-device", otherDevice.publicKey.toBase64()) }
    val shares: MutableMap<String, WrappedKey> = ConcurrentHashMap()
    val messages: MutableMap<String, JsonObject> = ConcurrentHashMap()
    val events = CopyOnWriteArrayList<JsonObject>()
    val reactions: MutableMap<String, String> = ConcurrentHashMap()
    val keyBackups: MutableMap<String, SealedText> = ConcurrentHashMap()
    val mutes: MutableMap<Pair<String, String?>, JsonObject> = ConcurrentHashMap()
    val waitingDevices: MutableMap<String, String> = ConcurrentHashMap()
    val requests = CopyOnWriteArrayList<String>()
    val pushTokens = CopyOnWriteArrayList<String>()
    val sockets = CopyOnWriteArrayList<WebSocket>()
    val chats = CopyOnWriteArrayList(listOf(SYNC_CHAT))
    var role = "adult"
    var approved = true
    var deactivation: String? = null
    var deleted = false
    var sessionValid = true
    var keyClaimable = true
    var shareForMe: WrappedKey? = null
    var readUpTo: String? = null
    var unread = 0
    var passwordSettings: JsonObject? = null
    var accessToken = "access-1"
    var refreshToken = "refresh-1"

    @Volatile
    var intercept: (method: String, path: String) -> MockResponse? = { _, _ -> null }

    private var clock = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS)
    private var tokenCount = 1
    private val server = MockWebServer()

    val url: String get() = server.url("/").toString()
    val realtimeUrl: String get() = url + "realtime"

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = respond(request)
        }
        server.start()
    }

    override fun close() = server.close()

    fun count(request: String): Int = requests.count { it == request }

    @Synchronized
    fun tick(): String {
        clock = clock.plus(1_000_123, ChronoUnit.MICROS)
        return clock.toString()
    }

    fun shareKeyWith(publicKey: String) {
        shareForMe = wrapKeyForDevice(publicKey, key)
    }

    fun receiveText(
        body: String,
        id: String = UUID.randomUUID().toString(),
        at: String = tick(),
        withKey: ByteArray = key,
    ): String {
        val sealed = encryptText(withKey, body)
        store(id, OTHER, at) {
            put("type", "text")
            put("ciphertext", sealed.ciphertext)
            put("iv", sealed.iv)
            put("enc_version", 1)
        }
        return id
    }

    fun receiveImage(id: String = UUID.randomUUID().toString()): String {
        store(id, OTHER, tick()) {
            put("type", "image")
            put("image_url", "https://midia.invalid/static/fotos/$id.jpg")
        }
        return id
    }

    fun edit(id: String, body: String, announce: Boolean = true) {
        val sealed = encryptText(key, body)
        change(id, mapOf("ciphertext" to JsonPrimitive(sealed.ciphertext), "iv" to JsonPrimitive(sealed.iv), "edited_at" to JsonPrimitive(tick())))
        if (announce) emit("message.updated", SYNC_CHAT, id)
    }

    fun textOf(id: String, withKey: ByteArray = key): String? {
        val message = messages[id] ?: return null
        return decryptText(withKey, SealedText(message.text("ciphertext") ?: return null, message.text("iv") ?: return null))
    }

    fun keySharedWithOther(): ByteArray? = shares["other-device"]?.let { unwrapKeyFromShare(otherDevice.privateKey, it) }

    fun emit(type: String, chatId: String?, entityId: String?, payload: JsonObject = JsonObject(emptyMap())) {
        val event = buildJsonObject {
            put("id", UUID.randomUUID().toString())
            put("type", type)
            put("tenant_id", TENANT)
            put("chat_id", chatId)
            put("entity_id", entityId)
            put("occurred_at", Instant.now().truncatedTo(ChronoUnit.MICROS).toString())
            put("payload", payload)
        }
        events.add(event)
        sockets.forEach { it.send(event.toString()) }
    }

    fun dropSockets() {
        sockets.forEach { it.close(1000, null) }
        sockets.clear()
    }

    private fun store(id: String, sender: String, at: String, fields: JsonObjectBuilder.() -> Unit) {
        messages[id] = buildJsonObject {
            put("id", id)
            put("chat_id", SYNC_CHAT)
            put("sender_member_id", sender)
            put("created_at", at)
            put("updated_at", at)
            put("is_deleted", false)
            fields()
        }
        emit("message.created", SYNC_CHAT, id)
    }

    private fun change(id: String, fields: Map<String, JsonElement>) {
        messages.computeIfPresent(id) { _, current -> JsonObject(current + fields + ("updated_at" to JsonPrimitive(tick()))) }
    }

    private fun respond(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.trimStart('/')
        val method = request.method
        requests.add("$method $path")
        intercept(method, path)?.let { return it }
        if (path == "auth/refresh") return refresh(request)
        if (path.startsWith("auth/") && method == "POST" && path != "auth/logout") return signIn()
        if (request.headers["Authorization"] != "Bearer $accessToken") return error(401, "invalid bearer token", plain = true)
        if (path.startsWith("devices/") && path.endsWith("/key-shares")) return json(listShares())
        if (path.startsWith("devices/") && method == "PATCH") {
            pushTokens += checkNotNull(Json.parseToJsonElement(request.body!!.utf8()).jsonObject.text("push_token"))
            return ok()
        }
        if (path.startsWith("devices/")) return json(deviceStatus())
        if (deleted) return error(401, "user deleted", plain = true)
        if (!approved || deactivation != null) return error(403, "device is not approved and active", plain = true)
        val body = request.body?.utf8().orEmpty()
        return when {
            path == "auth/me" -> json(user())
            path == "auth/logout" -> ok()
            path == "realtime" -> MockResponse.Builder().webSocketUpgrade(SocketListener()).build()
            path == "realtime/events" -> json(eventsAfter(request))
            path == "chats" -> json(buildJsonArray { chats.forEach { add(chat(it)) } })
            path == "crypto/password-settings" -> passwordSettings(method, body)
            path.startsWith("crypto/key-backups") -> keyBackup(method, path.removePrefix("crypto/key-backups").trimStart('/'), body)
            path == "members" -> MockResponse.Builder().body("[]").build()
            path.startsWith("admin/devices/") -> administer(method, path.split('/'))
            path == "child-mutes" -> json(JsonArray(mutes.values.toList()))
            path.startsWith("members/") && path.endsWith("/mute") -> mute(method, path.split('/')[1], request, body)
            path.startsWith("static/") -> MockResponse.Builder().body("conteúdo de $path").build()
            path.startsWith("chats/") -> inChat(method, path.split('/'), request, body)
            else -> error(404, "not found")
        }
    }

    private fun administer(method: String, path: List<String>): MockResponse {
        if (role != "adult") return error(403, "adult role required")
        val deviceId = path[2]
        if (deviceId == "pending") {
            return json(
                buildJsonArray {
                    waitingDevices.forEach { (id, publicKey) ->
                        add(
                            buildJsonObject {
                                put("id", id)
                                put("user_id", AUTH_USER)
                                put("member_id", OTHER)
                                put("name", "Bia")
                                put("public_key", publicKey)
                                put("created_at", "2026-01-01T10:00:00Z")
                            },
                        )
                    }
                },
            )
        }
        val publicKey = waitingDevices.remove(deviceId) ?: return error(404, "device not found")
        if (method == "POST") recipients[deviceId] = publicKey
        return ok()
    }

    private fun mute(method: String, childId: String, request: RecordedRequest, body: String): MockResponse {
        if (method == "DELETE") {
            mutes.remove(childId to request.url.queryParameter("scope"))
            return ok()
        }
        val scope = Json.parseToJsonElement(body).jsonObject.text("scope")
        val mute = buildJsonObject {
            put("child_member_id", childId)
            put("muted_by_member_id", SYNC_ME)
            put("scope", scope)
            put("expires_at", "2999-01-01T00:00:00Z")
        }
        mutes[childId to scope] = mute
        return json(mute)
    }

    private fun passwordSettings(method: String, body: String): MockResponse {
        when (method) {
            "PUT" -> passwordSettings = Json.parseToJsonElement(body).jsonObject
            "DELETE" -> passwordSettings = null
        }
        return if (method == "GET") json(passwordSettings ?: JsonNull) else ok()
    }

    private fun keyBackup(method: String, chatId: String, body: String): MockResponse {
        when (method) {
            "GET" -> return json(
                buildJsonArray {
                    keyBackups.forEach { (id, sealed) ->
                        add(buildJsonObject { put("chat_id", id); put("ciphertext", sealed.ciphertext); put("iv", sealed.iv) })
                    }
                },
            )
            "DELETE" -> keyBackups.clear()
            else -> {
                if (chatId !in chats) return error(403, "forbidden")
                val sent = Json.parseToJsonElement(body).jsonObject
                keyBackups[chatId] = SealedText(sent.text("ciphertext")!!, sent.text("iv")!!)
            }
        }
        return ok()
    }

    private fun inChat(method: String, path: List<String>, request: RecordedRequest, body: String): MockResponse {
        if (path[1] !in chats) return error(403, "forbidden")
        val action = path.getOrNull(2)
        return when {
            action == null -> json(chat(path[1]))
            action == "messages" && method == "GET" -> json(page(path[1], request))
            path.size == 3 && action == "messages" && method == "POST" -> create(Json.parseToJsonElement(body).jsonObject)
            action == "messages" && path.size == 4 -> modify(method, path[3], body)
            path.getOrNull(4) == "image" || path.getOrNull(4) == "audio" -> upload(path[3], path[4])
            path.getOrNull(4) == "reaction" -> react(method, path[3], body)
            action == "reactions" -> json(listReactions())
            action == "read" -> read(Json.parseToJsonElement(body).jsonObject.text("read_up_to"))
            action == "key-claim" -> json(buildJsonObject { put("granted", keyClaimable) })
            action == "key-recipients" -> json(listRecipients())
            action == "devices" -> saveShare(path[3], Json.parseToJsonElement(body).jsonObject)
            else -> error(404, "not found")
        }
    }

    private fun create(body: JsonObject): MockResponse {
        val id = checkNotNull(body.text("id"))
        if (id in messages) {
            return json(buildJsonObject { put("id", id); put("duplicate", true) })
        }
        store(id, SYNC_ME, tick()) { body.forEach { (name, value) -> put(name, value) } }
        return json(buildJsonObject { put("id", id) })
    }

    private fun modify(method: String, id: String, body: String): MockResponse {
        if (id !in messages) return error(403, "forbidden")
        if (method == "DELETE") {
            change(id, mapOf("is_deleted" to JsonPrimitive(true), "deleted_at" to JsonPrimitive(tick()), "ciphertext" to JsonNull, "iv" to JsonNull))
            emit("message.deleted", SYNC_CHAT, id)
        } else {
            val sent = Json.parseToJsonElement(body).jsonObject
            change(id, mapOf("ciphertext" to sent.getValue("ciphertext"), "iv" to sent.getValue("iv"), "edited_at" to JsonPrimitive(tick())))
            emit("message.updated", SYNC_CHAT, id)
        }
        return ok()
    }

    private fun upload(id: String, kind: String): MockResponse {
        val url = "https://midia.invalid/static/$kind/$id.jpg"
        change(id, mapOf("${kind}_url" to JsonPrimitive(url)))
        emit("message.updated", SYNC_CHAT, id)
        return json(buildJsonObject { put("url", url) })
    }

    private fun react(method: String, id: String, body: String): MockResponse {
        if (method == "DELETE") reactions.remove(id) else reactions[id] = checkNotNull(Json.parseToJsonElement(body).jsonObject.text("emoji"))
        emit("reaction.updated", SYNC_CHAT, id)
        return ok()
    }

    private fun read(at: String?): MockResponse {
        readUpTo = at
        unread = 0
        return ok()
    }

    private fun saveShare(deviceId: String, body: JsonObject): MockResponse {
        shares[deviceId] = WrappedKey(body.text("ephemeral_public_key")!!, body.text("iv")!!, body.text("ciphertext")!!)
        return ok()
    }

    private fun page(chatId: String, request: RecordedRequest): JsonElement {
        val limit = request.url.queryParameter("limit")!!.toInt()
        val changedAfter = request.url.queryParameter("changed_after")
        val changedAfterId = request.url.queryParameter("changed_after_id")
        val rows = messages.values.filter { it.text("chat_id") == chatId }
        val selected = if (changedAfter != null) {
            val cursor = Instant.parse(changedAfter)
            rows.filter {
                val at = Instant.parse(it.text("updated_at"))
                at > cursor || (at == cursor && changedAfterId != null && it.text("id")!! > changedAfterId)
            }.sortedWith(compareBy({ Instant.parse(it.text("updated_at")) }, { it.text("id") })).take(limit)
        } else {
            val before = Instant.parse(request.url.queryParameter("before"))
            rows.filter { Instant.parse(it.text("created_at")) < before }.sortedBy { Instant.parse(it.text("created_at")) }.takeLast(limit)
        }
        return buildJsonArray { selected.forEach(::add) }
    }

    private fun eventsAfter(request: RecordedRequest): JsonElement {
        val after = Instant.parse(request.url.queryParameter("after"))
        val limit = request.url.queryParameter("limit")!!.toInt()
        return buildJsonArray { events.filter { Instant.parse(it.text("occurred_at")) > after }.take(limit).forEach(::add) }
    }

    private fun chat(id: String) = buildJsonObject {
        val last = messages.values.filter { it.text("chat_id") == id && it.text("is_deleted") != "true" }.maxByOrNull { Instant.parse(it.text("created_at")) }
        put("id", id)
        put("tenant_id", TENANT)
        put("is_group", false)
        put("name", "Conversa")
        put("last_message_type", last?.text("type"))
        put("last_message_at", last?.text("created_at"))
        put("last_message_ciphertext", last?.text("ciphertext"))
        put("last_message_iv", last?.text("iv"))
        put("participant_ids", buildJsonArray { add(JsonPrimitive(SYNC_ME)); add(JsonPrimitive(OTHER)) })
        put("read_up_to", buildJsonObject { readUpTo?.let { put(SYNC_ME, it) } })
        put("unread_by", buildJsonObject { put(SYNC_ME, unread) })
    }

    private fun listReactions() = buildJsonArray {
        reactions.forEach { (id, emoji) -> add(buildJsonObject { put("message_id", id); put("member_id", SYNC_ME); put("emoji", emoji) }) }
    }

    private fun listRecipients() = buildJsonArray {
        recipients.forEach { (id, publicKey) -> add(buildJsonObject { put("id", id); put("public_key", publicKey) }) }
    }

    private fun listShares() = buildJsonArray {
        shareForMe?.let {
            add(
                buildJsonObject {
                    put("chat_id", SYNC_CHAT)
                    put("ephemeral_public_key", it.ephemeralPublicKey)
                    put("iv", it.iv)
                    put("ciphertext", it.ciphertext)
                },
            )
        }
    }

    private fun deviceStatus() = buildJsonObject {
        put("approved", approved)
        put("active", approved && deactivation == null)
        put("reason", deactivation)
    }

    private fun user() = buildJsonObject {
        put("id", AUTH_USER)
        put("member_id", SYNC_ME)
        put("tenant_id", TENANT)
        put("name", "Pai")
        put("role", role)
    }

    private fun signIn(): MockResponse {
        sessionValid = true
        return json(tokens())
    }

    private fun refresh(request: RecordedRequest): MockResponse {
        val sent = Json.parseToJsonElement(request.body!!.utf8()).jsonObject.text("refresh_token")
        if (!sessionValid || sent != refreshToken) return error(401, "authentication required")
        tokenCount++
        accessToken = "access-$tokenCount"
        refreshToken = "refresh-$tokenCount"
        return json(tokens())
    }

    private fun tokens() = buildJsonObject {
        put("access_token", accessToken)
        put("refresh_token", refreshToken)
        put("user", user())
    }

    private inner class SocketListener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            sockets.add(webSocket)
            webSocket.send("""{"type":"hello"}""")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            sockets.remove(webSocket)
        }
    }

    companion object {
        fun ok(): MockResponse = MockResponse.Builder().body("""{"ok":true}""").build()

        fun error(status: Int, message: String, plain: Boolean = false): MockResponse =
            MockResponse.Builder().code(status).body(if (plain) message else """{"error":"$message"}""").build()

        private fun json(value: JsonElement): MockResponse = MockResponse.Builder().body(Buffer().writeUtf8(value.toString())).build()

        private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull
    }
}
