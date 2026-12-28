package com.archieapps.chatapp.data.media

import com.archieapps.chatapp.core.network.ApiClient
import com.archieapps.chatapp.core.network.isRefusal
import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.messages.MessageRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class MediaDownloads(
    private val client: ApiClient,
    private val messages: MessageRepository,
    private val storage: MediaStorage,
    private val scope: CoroutineScope,
    private val gallery: Gallery,
    private val memberId: () -> String?,
) {
    private class Task(val messageId: String) {
        val started = AtomicBoolean()

        @Volatile
        var justReceived = false
        val result = CompletableDeferred<String?>()
    }

    private class Finished(val task: Task, val path: String)

    private val tasks = ConcurrentHashMap<String, Task>()
    private val failed = ConcurrentHashMap<String, Boolean>()
    private val urgent = Channel<Task>(Channel.UNLIMITED)
    private val background = Channel<Task>(Channel.UNLIMITED)
    private val finished = Channel<Finished>(Channel.UNLIMITED)

    fun start() {
        repeat(MAX_DOWNLOADS) { scope.launch { work() } }
        scope.launch { save() }
    }

    fun enqueue(messageIds: Collection<String>, justReceived: Boolean = false) = messageIds.forEach {
        val task = request(it, background)
        if (justReceived) task.justReceived = true
    }

    suspend fun ensure(message: Message): String? {
        val local = message.audio?.localPath ?: message.image?.localPath ?: message.image?.pendingSource
        if (local != null && isUsable(File(local))) return local
        return request(message.id, urgent).result.await()
    }

    fun retryFailed() {
        for ((messageId, justReceived) in failed.toMap()) {
            failed.remove(messageId)
            enqueue(listOf(messageId), justReceived)
        }
    }

    fun reset() {
        failed.clear()
        for (task in tasks.values) if (task.started.compareAndSet(false, true)) finish(task, null)
    }

    private fun request(messageId: String, queue: Channel<Task>): Task {
        val created = Task(messageId)
        val existing = tasks.putIfAbsent(messageId, created)
        if (existing == null || queue === urgent) queue.trySend(existing ?: created)
        return existing ?: created
    }

    private suspend fun work() {
        while (true) {
            val task = select {
                urgent.onReceive { it }
                background.onReceive { it }
            }
            if (!task.started.compareAndSet(false, true)) continue
            val path = try {
                download(task.messageId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!error.isRefusal) failed[task.messageId] = task.justReceived
                null
            }
            if (path == null) finish(task, null) else finished.send(Finished(task, path))
        }
    }

    private suspend fun download(messageId: String): String? {
        val message = messages.message(messageId)?.takeUnless { it.isDeleted } ?: return null
        val url = message.audio?.remoteUrl ?: message.image?.remoteUrl ?: return null
        val kind = if (message.type == MessageType.AUDIO) MediaKind.AUDIO else MediaKind.IMAGE
        val extension = EXTENSION.find(url.substringBefore('?'))?.groupValues?.get(1)?.lowercase()
            ?: if (kind == MediaKind.AUDIO) "m4a" else "jpg"
        val target = File(storage.chatDirectory(kind, message.chatId), "$messageId.$extension")
        if (!isUsable(target)) client.download(url, target)
        return target.path
    }

    private suspend fun save() {
        for (first in finished) {
            val batch = generateSequence(first) { finished.tryReceive().getOrNull() }.toList()
            val saved = try {
                messages.saveMediaPaths(batch.associate { it.task.messageId to it.path })
                true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            batch.forEach { finish(it.task, it.path.takeIf { saved }) }
            if (saved) batch.filter { it.task.justReceived }.forEach { keepInGallery(it.task.messageId, it.path) }
        }
    }

    private fun keepInGallery(messageId: String, path: String) = scope.launch {
        val message = messages.message(messageId) ?: return@launch
        if (message.type == MessageType.IMAGE && message.senderId != memberId()) gallery.save(File(path))
    }

    private fun finish(task: Task, path: String?) {
        tasks.remove(task.messageId, task)
        task.result.complete(path)
    }

    private fun isUsable(file: File): Boolean = file.length() > 0

    private companion object {
        const val MAX_DOWNLOADS = 4
        val EXTENSION = Regex("\\.([a-zA-Z0-9]+)$")
    }
}
