package com.archieapps.chatapp.ui.conversation

import android.graphics.BitmapFactory
import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.childSendBlock
import com.archieapps.chatapp.data.messages.createReplySnapshot
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.home.ChatRowState
import com.archieapps.chatapp.ui.home.chatRow
import com.archieapps.chatapp.ui.photo.ViewerActions
import com.archieapps.chatapp.ui.photo.ViewerPhoto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

private const val FILE_TIMEOUT = 20_000L
private const val TEXT_TIMEOUT = 8_000L
private const val IMAGE_TIMEOUT = 30_000L

fun snapshotOf(message: Message, source: ConversationSource): ReplySnapshot {
    val mine = message.senderId == source.user.id
    val name = if (mine) source.user.name else source.members[message.senderId]?.name
    return createReplySnapshot(message, name ?: "Participante")
}

fun imageMessage(
    id: String,
    chatId: String,
    senderId: String,
    file: File,
    width: Int,
    height: Int,
    reply: ReplySnapshot?,
): Message {
    val image = ImageAttachment(null, file.path, null, width, height, file.length())
    return Message(id, chatId, senderId, MessageType.IMAGE, System.currentTimeMillis(), image = image, replyTo = reply)
}

class PhotoDesk(
    private val chatId: String,
    private val user: AppUser,
    private val container: AppContainer,
    private val messenger: Messenger,
    scope: CoroutineScope,
    private val source: Flow<ConversationSource>,
    private val onDelete: (messageId: String) -> Unit = {},
) : ViewerActions {
    private val data = container.data

    val all: StateFlow<List<ViewerPhoto>?> = combine(
        data.messages.changes(chatId).map { data.messages.images(chatId) }.distinctUntilChanged(),
        source,
    ) { images, source -> viewerPhotos(images, source) }.distinctUntilChanged().flowOn(Dispatchers.Default).whileShown(scope, null)

    val chats: StateFlow<List<ChatRowState>?> = combine(
        data.chats.changes().map { data.chats.chats(user.tenantId) },
        container.memberMap(user.tenantId),
    ) { chats, members ->
        val today = System.currentTimeMillis().toLocalTime().toLocalDate()
        chats.filter { user.id in it.participants }.map { chatRow(it, user.id, members, today) }.filterNot { it.deleted }
    }.flowOn(Dispatchers.Default).whileShown(scope, null)

    override fun canDelete(photo: ViewerPhoto): Boolean =
        photo.mine && System.currentTimeMillis() - photo.createdAt <= MODIFY_WINDOW

    override fun load(messageId: String) = container.downloads.enqueue(listOf(messageId))

    override suspend fun file(messageId: String): File? = withTimeoutOrNull(FILE_TIMEOUT) {
        data.messages.message(messageId)?.let { container.downloads.ensure(it) }?.let(::File)
    }

    override suspend fun save(file: File): Boolean = container.gallery.save(file)
    override fun reply(messageId: String, text: String) = replyToPhoto(messageId, text)
    override fun forward(messageId: String, chatId: String) = forwardPhoto(messageId, chatId)
    override fun notify(text: String) = messenger.toast(text, overMedia = true)

    override fun delete(messageId: String) = messenger.confirm(
        "Apagar mensagem",
        "Tem certeza que deseja apagar esta mensagem? Essa ação não pode ser desfeita.",
        "Apagar",
    ) {
        onDelete(messageId)
        container.scope.launch {
            val message = data.messages.message(messageId) ?: return@launch
            if (canModify(message, user.id, System.currentTimeMillis())) {
                container.outbox.delete(messageId)
            } else if (!message.isDeleted) {
                messenger.alert(
                    "Não foi possível apagar",
                    "Mensagens só podem ser apagadas até 1 hora depois de enviadas.",
                )
            }
        }
    }

    private fun replyToPhoto(messageId: String, text: String) {
        container.scope.launch {
            val message = data.messages.message(messageId)?.takeUnless { it.isDeleted }
            if (message == null) {
                notify("Imagem indisponível no momento")
                return@launch
            }
            val reply = Message(
                id = UUID.randomUUID().toString(),
                chatId = chatId,
                senderId = user.id,
                type = MessageType.TEXT,
                createdAt = System.currentTimeMillis(),
                content = text,
                replyTo = snapshotOf(message, source.first()),
            )
            notify(
                when (deliver(reply, TEXT_TIMEOUT)) {
                    MessageStatus.SENT -> "Resposta enviada"
                    MessageStatus.FAILED -> "Não foi possível enviar a resposta"
                    MessageStatus.SENDING -> "A resposta será enviada quando houver conexão"
                },
            )
        }
    }

    private fun forwardPhoto(messageId: String, targetChatId: String) {
        container.scope.launch {
            val chat = data.chats.chat(targetChatId)
            val blocked = chat == null || user.role == UserRole.CHILD &&
                childSendBlock(container.sync.childMutes.value, user.id, chat.isGroup, chat.participants, System.currentTimeMillis()) != null
            if (blocked) {
                notify("Não foi possível encaminhar")
                return@launch
            }
            notify("Encaminhando imagem…")
            notify(
                when (copyTo(messageId, targetChatId)?.let { deliver(it, IMAGE_TIMEOUT) }) {
                    MessageStatus.SENT -> "Imagem encaminhada"
                    MessageStatus.SENDING -> "A imagem será enviada quando houver conexão"
                    MessageStatus.FAILED, null -> "Não foi possível encaminhar"
                },
            )
        }
    }

    private suspend fun copyTo(messageId: String, targetChatId: String): Message? {
        val original = file(messageId) ?: return null
        val image = data.messages.message(messageId)?.image ?: return null
        val id = UUID.randomUUID().toString()
        val target = File(data.media.chatDirectory(MediaKind.IMAGE, targetChatId), "$id.jpg")
        return withContext(Dispatchers.IO) {
            try {
                original.copyTo(target)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(target.path, bounds)
                imageMessage(id, targetChatId, user.id, target, image.width ?: bounds.outWidth, image.height ?: bounds.outHeight, null)
            } catch (_: IOException) {
                target.delete()
                null
            }
        }
    }

    private suspend fun deliver(message: Message, timeout: Long): MessageStatus {
        container.outbox.send(message)
        if (!container.online.value) return MessageStatus.SENDING
        return withTimeoutOrNull(timeout) {
            data.messages.changes(message.chatId)
                .map { data.messages.message(message.id)?.status ?: MessageStatus.FAILED }
                .first { it != MessageStatus.SENDING }
        } ?: MessageStatus.SENDING
    }
}
