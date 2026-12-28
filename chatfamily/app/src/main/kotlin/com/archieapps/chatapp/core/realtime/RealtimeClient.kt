package com.archieapps.chatapp.core.realtime

import com.archieapps.chatapp.core.network.ApiClient
import com.archieapps.chatapp.core.network.ApiException
import com.archieapps.chatapp.core.network.OfflineException
import com.archieapps.chatapp.core.network.backoffMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.EOFException
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

@Serializable
data class RealtimeEvent(
    val id: String,
    val type: String,
    @SerialName("chat_id") val chatId: String? = null,
    @SerialName("entity_id") val entityId: String? = null,
    @SerialName("occurred_at") val occurredAt: String,
    val payload: JsonObject = JsonObject(emptyMap()),
) {
    fun text(name: String): String? = (payload[name] as? JsonPrimitive)?.contentOrNull
}

enum class Refresh { NONE, CHATS, EVERYTHING }

interface RealtimeHandler {
    suspend fun apply(events: List<RealtimeEvent>, refresh: Refresh)
}

interface EventCursor {
    suspend fun load(): String?
    suspend fun save(value: String)
}

data class RealtimeTiming(val reconnect: Long = 1_000, val maxReconnect: Long = 30_000, val stable: Long = 5_000)

class RealtimeClient(
    http: OkHttpClient,
    private val url: String,
    private val api: ApiClient,
    private val events: suspend (after: String, limit: Int) -> List<RealtimeEvent>,
    private val cursor: EventCursor,
    private val handler: RealtimeHandler,
    private val timing: RealtimeTiming = RealtimeTiming(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private sealed interface Frame {
        data object Opened : Frame
        data class Text(val value: String) : Frame
    }

    private class Applied : LinkedHashMap<String, Unit>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > SEEN_LIMIT
    }

    private val sockets = http.newBuilder().pingInterval(20, TimeUnit.SECONDS).build()
    private val applied = Applied()
    private var serverFailures = 0

    suspend fun run(): Nothing {
        applied.clear()
        var failures = 0
        while (true) {
            val startedAt = System.nanoTime()
            try {
                connect()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                val lasted = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                failures = if (lasted >= timing.stable) 1 else failures + 1
            }
            delay(backoffMillis(failures, timing.reconnect, timing.maxReconnect))
        }
    }

    private suspend fun connect() {
        val frames = Channel<Frame>(Channel.UNLIMITED)
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${api.freshAccessToken(TOKEN_MARGIN)}")
            .build()
        val socket = sockets.newWebSocket(request, Listener(frames))
        try {
            catchUp(Refresh.CHATS)
            check(frames.receive() is Frame.Opened)
            catchUp(Refresh.NONE)
            for (frame in frames) {
                val batch = generateSequence(frame) { frames.tryReceive().getOrNull() }.toList()
                receive(batch.filterIsInstance<Frame.Text>().map { it.value })
            }
        } finally {
            socket.cancel()
        }
    }

    private suspend fun receive(texts: List<String>) {
        val messages = texts.mapNotNull(::parse)
        process(messages.mapNotNull(::toEvent), Refresh.NONE)
        if (messages.any { (it["type"] as? JsonPrimitive)?.contentOrNull == "resync" }) catchUp(Refresh.NONE)
    }

    private fun parse(text: String): JsonObject? = try {
        api.json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

    private fun toEvent(message: JsonObject): RealtimeEvent? {
        if ("occurred_at" !in message) return null
        return try {
            api.json.decodeFromJsonElement<RealtimeEvent>(message)
        } catch (_: SerializationException) {
            null
        }
    }

    private suspend fun catchUp(refresh: Refresh) {
        val startedAt = now()
        val saved = cursor.load()?.let(::toInstant)
        val oldest = Instant.ofEpochMilli(api.serverTime(startedAt)).minus(REPLAY_LIMIT)
        if (saved == null || saved < oldest) {
            handler.apply(emptyList(), Refresh.EVERYTHING)
            cursor.save(Instant.ofEpochMilli(api.serverTime(startedAt)).toString())
            return
        }
        var after = saved.minus(OVERLAP).toString()
        var pending = refresh
        while (true) {
            val page = events(after, PAGE_SIZE)
            process(page, pending)
            if (page.size < PAGE_SIZE) return
            pending = Refresh.NONE
            after = page.last().occurredAt
        }
    }

    private suspend fun process(received: List<RealtimeEvent>, refresh: Refresh) {
        val fresh = received.filter { it.id !in applied }.distinctBy { it.id }
        if (fresh.isEmpty() && refresh == Refresh.NONE) return
        try {
            handler.apply(fresh, refresh)
            serverFailures = 0
        } catch (error: ApiException) {
            if (error.status < 500 || ++serverFailures < SERVER_FAILURE_LIMIT) throw error
            serverFailures = 0
        }
        fresh.forEach { applied[it.id] = Unit }
        advance(fresh)
    }

    private suspend fun advance(events: List<RealtimeEvent>) {
        val newest = events.maxByOrNull { toInstant(it.occurredAt) ?: Instant.EPOCH } ?: return
        val reached = toInstant(newest.occurredAt) ?: return
        val saved = cursor.load()?.let(::toInstant)
        if (saved == null || reached > saved) cursor.save(newest.occurredAt)
    }

    private fun toInstant(value: String): Instant? = try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeException) {
        null
    }

    private class Listener(private val frames: Channel<Frame>) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            frames.trySend(Frame.Opened)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            frames.trySend(Frame.Text(text))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            frames.close(EOFException("Realtime closed"))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            frames.close(OfflineException(t))
        }
    }

    private companion object {
        const val PAGE_SIZE = 500
        const val SEEN_LIMIT = 2_000
        const val SERVER_FAILURE_LIMIT = 5
        const val TOKEN_MARGIN = 30_000L
        val OVERLAP: Duration = Duration.ofSeconds(10)
        val REPLAY_LIMIT: Duration = Duration.ofDays(6)
    }
}
