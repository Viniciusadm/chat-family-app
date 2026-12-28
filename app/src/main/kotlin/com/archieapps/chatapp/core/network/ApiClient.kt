package com.archieapps.chatapp.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val OFFLINE_MESSAGE =
    "Não foi possível conectar ao servidor. Verifique a URL da API e sua conexão."
private const val INACTIVE_DEVICE = "device is not approved and active"

class ApiException(val status: Int, message: String) : IOException(message)

class OfflineException(cause: Throwable) : IOException(OFFLINE_MESSAGE, cause)

val Throwable.isRefusal: Boolean
    get() = this is ApiException && status in 400..499 && status !in setOf(401, 408, 429)

sealed interface SessionSignal {
    data class Rejected(val reason: String) : SessionSignal
    data object DeviceInactive : SessionSignal
}

fun backoffMillis(failures: Int, base: Long, max: Long): Long = minOf(max, base shl (failures - 1).coerceIn(0, 20))

fun createHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()
    .also { it.dispatcher.maxRequestsPerHost = 16 }

class ApiClient(
    baseUrl: String,
    http: OkHttpClient,
    private val tokens: TokenStore,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val base = baseUrl.toHttpUrl()
    private val transfers = http
    private val requests = http.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    private val refreshLock = Mutex()
    private val signalChannel = Channel<SessionSignal>(Channel.BUFFERED)

    @Volatile
    private var clockOffset = 0L

    val signals: Flow<SessionSignal> = signalChannel.receiveAsFlow()

    fun serverTime(deviceTime: Long = now()): Long = deviceTime + clockOffset

    suspend inline fun <reified T> get(path: String, query: Map<String, String?> = emptyMap()): T =
        decode(send("GET", path, query))

    suspend inline fun <reified B, reified T> send(method: String, path: String, body: B, authenticated: Boolean = true): T =
        decode(send(method, path, body = jsonBody(json.encodeToString(body)), authenticated = authenticated))

    inline fun <reified T> decode(text: String): T = try {
        json.decodeFromString<T>(text)
    } catch (error: SerializationException) {
        throw OfflineException(error)
    }

    fun jsonBody(text: String): RequestBody = text.toRequestBody(JSON_TYPE)

    suspend fun send(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: RequestBody? = null,
        authenticated: Boolean = true,
    ): String {
        val request = Request.Builder().url(url(path, query)).method(method, body ?: emptyBody(method)).build()
        return execute(requests, request, authenticated) { it.body.string() }
    }

    suspend fun upload(path: String, file: File, name: String, contentType: String): String {
        val part = file.asRequestBody(contentType.toMediaType())
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, part).build()
        val request = Request.Builder().url(url(path)).post(body).build()
        return execute(transfers, request, authenticated = true) { it.body.string() }
    }

    suspend fun download(remoteUrl: String, target: File) {
        val url = mediaUrl(remoteUrl) ?: throw ApiException(404, "media not found")
        val partial = File(target.path + ".part")
        try {
            execute(transfers, Request.Builder().url(url).build(), authenticated = true) { response ->
                target.parentFile?.mkdirs()
                partial.sink().buffer().use { it.writeAll(response.body.source()) }
            }
            if (partial.length() == 0L || !partial.renameTo(target)) throw IOException("Could not save media")
        } finally {
            partial.delete()
        }
    }

    suspend fun freshAccessToken(margin: Long): String {
        val current = tokens.current() ?: throw signedOut()
        val expiresAt = current.accessExpiresAt() ?: return current.access
        if (expiresAt - margin > serverTime()) return current.access
        return refresh(current, "session expired").access
    }

    private fun mediaUrl(remoteUrl: String): HttpUrl? {
        val path = remoteUrl.toHttpUrlOrNull()?.encodedPath ?: return null
        val stored = path.substringAfter("/static/", missingDelimiterValue = "").ifEmpty { return null }
        return base.newBuilder().addPathSegment("static").addEncodedPathSegments(stored).build()
    }

    private fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val builder = base.newBuilder().addPathSegments(path)
        query.forEach { (name, value) -> if (value != null) builder.addQueryParameter(name, value) }
        return builder.build()
    }

    private fun emptyBody(method: String): RequestBody? =
        if (method == "GET" || method == "DELETE") null else ByteArray(0).toRequestBody()

    private suspend fun <T> execute(
        client: OkHttpClient,
        request: Request,
        authenticated: Boolean,
        read: (Response) -> T,
    ): T {
        if (!authenticated) return client.newCall(request).await(read)
        val sent = tokens.current() ?: throw signedOut()
        try {
            return client.newCall(request.authorized(sent)).await(read)
        } catch (error: ApiException) {
            if (error.status != 401) throw noticed(error)
            val renewed = refresh(sent, error.message.orEmpty())
            return try {
                client.newCall(request.authorized(renewed)).await(read)
            } catch (retried: ApiException) {
                throw noticed(retried)
            }
        }
    }

    private fun noticed(error: ApiException): ApiException {
        if (error.status != 403 || error.message != INACTIVE_DEVICE) return error
        signalChannel.trySend(SessionSignal.DeviceInactive)
        return ApiException(401, INACTIVE_DEVICE)
    }

    private suspend fun refresh(sent: Tokens, reason: String): Tokens = scope.async {
        refreshLock.withLock {
            val current = tokens.current() ?: throw signedOut()
            if (current.access != sent.access) return@withLock current
            val body = jsonBody(json.encodeToString(RefreshRequest(current.refresh)))
            val request = Request.Builder().url(url("auth/refresh")).post(body).build()
            val renewed = try {
                decode<RefreshResponse>(requests.newCall(request).await { it.body.string() })
            } catch (error: ApiException) {
                if (error.status !in setOf(400, 401, 403)) throw error
                if (tokens.replace(current, null)) signalChannel.trySend(SessionSignal.Rejected(reason))
                throw ApiException(401, reason)
            }
            val next = Tokens(renewed.accessToken, renewed.refreshToken)
            if (!tokens.replace(current, next)) throw signedOut()
            next
        }
    }.await()

    private fun signedOut() = ApiException(401, "authentication required")

    private fun Request.authorized(session: Tokens): Request =
        newBuilder().header("Authorization", "Bearer ${session.access}").build()

    private suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(OfflineException(e))

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            response.headers.getDate("Date")?.let { date -> clockOffset = date.time - now() }
                            if (!response.isSuccessful) throw ApiException(response.code, errorMessage(response))
                            read(response)
                        }
                    }
                    result.fold(continuation::resume) { error ->
                        val offline = error is IOException && error !is ApiException
                        continuation.resumeWithException(if (offline) OfflineException(error) else error)
                    }
                }
            },
        )
    }

    private fun errorMessage(response: Response): String {
        val text = response.body.string()
        val described = try {
            ((json.parseToJsonElement(text) as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull
        } catch (_: SerializationException) {
            null
        }
        return described ?: text.trim().ifEmpty { "HTTP ${response.code}" }
    }

    @Serializable
    private data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

    @Serializable
    private data class RefreshResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
    )

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()
    }
}

inline fun <T> ignoringNetworkErrors(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (_: IOException) {
    null
}
