package com.archieapps.chatapp.data.sync

import com.archieapps.chatapp.core.network.ApiException
import com.archieapps.chatapp.core.network.backoffMillis
import com.archieapps.chatapp.core.network.isRefusal
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.PendingOp
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.keys.KeyExchange
import com.archieapps.chatapp.data.messages.ENC_VERSION
import com.archieapps.chatapp.data.remote.Api
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class RefusedEdit(val chatId: String, val body: String)

data class RetryTiming(val first: Long = 2_000, val max: Long = 5 * 60_000)

class Outbox(
    private val api: Api,
    private val data: DataLayer,
    private val exchange: KeyExchange,
    private val timing: RetryTiming = RetryTiming(),
) {
    private enum class Outcome { DONE, RETRY, OFFLINE }

    private class MissingKeyException : IOException("Conversation key unavailable for encryption")

    private val messages = data.messages
    private val textSignal = Channel<Unit>(Channel.CONFLATED)
    private val mediaSignal = Channel<Unit>(Channel.CONFLATED)
    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val refusals = MutableSharedFlow<RefusedEdit>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    @Volatile
    private var uploading: String? = null

    val refusedEdits: SharedFlow<RefusedEdit> = refusals.asSharedFlow()

    suspend fun run(user: AppUser): Unit = coroutineScope {
        refused.clear()
        launch { lane(textSignal) { deliverTexts(user) and deliverOps(user) and deliverReactions(user) and deliverReads() } }
        launch { lane(mediaSignal) { deliverMedia(user) } }
    }

    suspend fun send(message: Message) {
        messages.insertLocal(message.copy(status = MessageStatus.SENDING))
        wake()
    }

    suspend fun retry(messageId: String) {
        refused.remove(messageId)
        messages.updateUnsentStatus(messageId, MessageStatus.SENDING)
        wake()
    }

    suspend fun edit(messageId: String, body: String) {
        messages.edit(messageId, body)
        refused.remove(messageId)
        wake()
    }

    suspend fun delete(messageId: String) {
        messages.delete(messageId)
        wake()
    }

    suspend fun react(chatId: String, messageId: String, userId: String, emoji: String?) {
        if (emoji == null) {
            data.reactions.markRemoving(chatId, messageId, userId)
        } else {
            data.reactions.addPending(chatId, messageId, userId, emoji)
        }
        wake()
    }

    suspend fun read(chatId: String, memberId: String, lastMessageAt: Long) {
        data.chats.readLocally(chatId, memberId, lastMessageAt + 1)
        wake()
    }

    fun retryRefused() {
        refused.clear()
        wake()
    }

    fun wake() {
        textSignal.trySend(Unit)
        mediaSignal.trySend(Unit)
    }

    private suspend fun lane(signal: Channel<Unit>, deliver: suspend () -> Boolean): Nothing {
        var failures = 0
        while (true) {
            val clean = try {
                deliver()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            if (clean) {
                failures = 0
                signal.receive()
            } else {
                failures++
                withTimeoutOrNull(backoffMillis(failures, timing.first, timing.max)) { signal.receive() }
            }
        }
    }

    private suspend fun deliverTexts(user: AppUser): Boolean =
        deliverMessages(messages.unsent(MessageType.TEXT), user) { sendText(it, user) }

    private suspend fun deliverMedia(user: AppUser): Boolean {
        val pending = messages.unsent(MessageType.AUDIO) + messages.unsent(MessageType.IMAGE)
        return deliverMessages(pending.sortedBy { it.createdAt }, user) {
            uploading = it.id
            try {
                sendMedia(it)
            } finally {
                uploading = null
                textSignal.trySend(Unit)
            }
        }
    }

    private suspend fun deliverMessages(pending: List<Message>, user: AppUser, send: suspend (Message) -> Unit): Boolean {
        var clean = true
        for (listed in pending) {
            if (listed.senderId != user.id || listed.id in refused) continue
            val message = messages.message(listed.id) ?: continue
            if (message.status == MessageStatus.SENT || message.isDeleted) continue
            if (message.status == MessageStatus.FAILED) messages.updateUnsentStatus(message.id, MessageStatus.SENDING)
            val outcome = attempt(onRefusal = { refused.add(message.id) }) { send(message) }
            if (outcome == Outcome.DONE && message.id !in refused) continue
            messages.updateUnsentStatus(message.id, MessageStatus.FAILED)
            if (outcome == Outcome.OFFLINE) return false
            if (outcome == Outcome.RETRY) clean = false
        }
        return clean
    }

    private suspend fun sendText(message: Message, user: AppUser) {
        prepareKey(message.chatId, user)
        val attempted = messages.sealed(message.id)
        val sealed = data.keys.encrypt(message.chatId, message.content) ?: throw MissingKeyException()
        if (attempted == null) messages.updateSealed(message.id, sealed, ENC_VERSION)
        val duplicate = api.createText(message.chatId, message.id, sealed, message.replyTo)
        if (duplicate && attempted != null) {
            val delivered = data.keys.decrypt(message.chatId, listOf(attempted)).single()
            messages.confirmSent(message.id, attempted, delivered)
        } else {
            messages.confirmSent(message.id, sealed, message.content)
        }
    }

    private suspend fun sendMedia(message: Message) {
        val path = message.audio?.localPath ?: message.image?.pendingSource ?: message.image?.localPath
        val file = path?.let(::File)?.takeIf { it.length() > 0 }
        if (file == null) {
            refused.add(message.id)
            return
        }
        val isAudio = message.type == MessageType.AUDIO
        if (isAudio) {
            api.createAudio(message.chatId, message.id, message.audio?.durationSeconds, message.replyTo)
        } else {
            api.createImage(message.chatId, message.id, message.replyTo)
        }
        if (messages.message(message.id)?.isDeleted != false) return
        val url = if (isAudio) {
            api.uploadAudio(message.chatId, message.id, file)
        } else {
            api.uploadImage(message.chatId, message.id, file)
        }
        messages.confirmUpload(message.id, url)
    }

    private suspend fun deliverOps(user: AppUser): Boolean {
        var clean = true
        for (listed in messages.pendingOps()) {
            if (listed.senderId != user.id || listed.id == uploading) continue
            val message = messages.message(listed.id) ?: continue
            val outcome = attempt(
                onRefusal = {
                    if (message.status == MessageStatus.SENT) messages.abandonOp(message.id) else messages.cancelUnsent(message.id)
                    if (message.pendingOp == PendingOp.UPDATE) refusals.emit(RefusedEdit(message.chatId, message.content))
                },
                onServerError = { if (messages.countOpAttempt(message.id) >= MAX_OP_ATTEMPTS) messages.abandonOp(message.id) },
            ) {
                when (message.pendingOp) {
                    PendingOp.DELETE -> deleteRemotely(message)
                    PendingOp.UPDATE -> editRemotely(message, user)
                    null -> Unit
                }
            }
            if (outcome == Outcome.OFFLINE) return false
            if (outcome == Outcome.RETRY) clean = false
        }
        return clean
    }

    private suspend fun deleteRemotely(message: Message) {
        api.deleteMessage(message.chatId, message.id)
        if (message.status == MessageStatus.SENT) {
            messages.confirmOp(message.id, PendingOp.DELETE)
        } else {
            messages.cancelUnsent(message.id)
        }
    }

    private suspend fun editRemotely(message: Message, user: AppUser) {
        prepareKey(message.chatId, user)
        val sealed = data.keys.encrypt(message.chatId, message.content) ?: throw MissingKeyException()
        api.editText(message.chatId, message.id, sealed)
        messages.confirmEdit(message.id, sealed, message.content)
        if (messages.message(message.id)?.pendingOp != null) textSignal.trySend(Unit)
    }

    private suspend fun deliverReactions(user: AppUser): Boolean {
        var clean = true
        for (reaction in data.reactions.pending()) {
            if (reaction.userId != user.id) continue
            val outcome = attempt(
                onRefusal = { data.reactions.discardPending(reaction.chatId, reaction.messageId, reaction.userId) },
            ) {
                if (reaction.removing) {
                    api.removeReaction(reaction.chatId, reaction.messageId)
                    data.reactions.confirmRemoved(reaction)
                } else {
                    api.saveReaction(reaction.chatId, reaction.messageId, reaction.emoji)
                    data.reactions.confirmSent(reaction)
                }
            }
            if (outcome == Outcome.OFFLINE) return false
            if (outcome == Outcome.RETRY) clean = false
        }
        return clean
    }

    private suspend fun deliverReads(): Boolean {
        var clean = true
        for ((chatId, readAt) in data.chats.pendingReads()) {
            val outcome = attempt(onRefusal = { data.chats.confirmRead(chatId, readAt) }) {
                api.markRead(chatId, readAt)
                data.chats.confirmRead(chatId, readAt)
            }
            if (outcome == Outcome.OFFLINE) return false
            if (outcome == Outcome.RETRY) clean = false
        }
        return clean
    }

    private suspend fun prepareKey(chatId: String, user: AppUser) {
        if (!exchange.prepare(chatId, canCreate = user.role == UserRole.ADULT)) throw MissingKeyException()
        exchange.distribute(chatId)
    }

    private suspend fun attempt(
        onRefusal: suspend () -> Unit,
        onServerError: suspend () -> Unit = {},
        action: suspend () -> Unit,
    ): Outcome = try {
        action()
        Outcome.DONE
    } catch (_: MissingKeyException) {
        Outcome.RETRY
    } catch (error: ApiException) {
        when {
            error.isRefusal -> {
                onRefusal()
                Outcome.DONE
            }
            error.status >= 500 -> {
                onServerError()
                Outcome.RETRY
            }
            else -> Outcome.OFFLINE
        }
    } catch (_: IOException) {
        Outcome.OFFLINE
    }

    private companion object {
        const val MAX_OP_ATTEMPTS = 5
    }
}
