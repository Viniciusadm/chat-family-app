package com.archieapps.chatapp.ui.conversation

import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.AudioAttachment
import com.archieapps.chatapp.data.ImageAttachment
import com.archieapps.chatapp.data.Message
import com.archieapps.chatapp.data.MessageStatus
import com.archieapps.chatapp.data.MessageType
import com.archieapps.chatapp.data.Reaction
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.childSendBlock
import com.archieapps.chatapp.data.messages.MessageWindow
import com.archieapps.chatapp.data.messages.createReplySnapshot
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.vibrateLightly
import com.archieapps.chatapp.ui.home.ChatRowState
import com.archieapps.chatapp.ui.home.chatRow
import com.archieapps.chatapp.ui.photo.PhotoDraft
import com.archieapps.chatapp.ui.photo.ViewerActions
import com.archieapps.chatapp.ui.photo.ViewerPhoto
import com.archieapps.chatapp.ui.voice.Recording
import com.archieapps.chatapp.ui.voice.VoiceCapture
import com.archieapps.chatapp.ui.voice.VoicePlayer
import com.archieapps.chatapp.ui.voice.VoiceRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

private const val READ_DELAY = 400L
private const val REVEAL_TIMEOUT = 30_000L

data class EditTarget(val messageId: String, val original: String, val createdAt: Long)

private data class Permissions(val closed: Boolean, val blocked: Boolean)

class ConversationViewModel(
    private val chatId: String,
    messageId: String?,
    private val container: AppContainer,
    private val messenger: Messenger,
    private val context: Context,
    private val processor: ImageProcessor,
    private val tools: ConversationTools,
) : ViewModel() {
    private val data = container.data
    private val outbox = container.outbox
    private val window = MessageWindow(chatId, data.messages, container.chatSync)
    private val currentUser = container.signedInUser()
    private val replying = MutableStateFlow<ReplySnapshot?>(null)
    private val edited = MutableStateFlow<EditTarget?>(null)
    private val target = MutableStateFlow<String?>(null)
    private var savedDraft = ""

    private val chosenPhoto = MutableStateFlow<PhotoDraft?>(null)
    private var opening: Job? = null

    val memberId: String = currentUser.id
    val photoDraft: StateFlow<PhotoDraft?> = chosenPhoto.asStateFlow()
    val draft = TextFieldState()
    val reply: StateFlow<ReplySnapshot?> = replying.asStateFlow()
    val editing: StateFlow<EditTarget?> = edited.asStateFlow()
    val jump: StateFlow<String?> = target.asStateFlow()

    private val source: StateFlow<ConversationSource?> =
        container.conversationSource(chatId, currentUser).whileShown(viewModelScope, null)

    val header: StateFlow<ConversationHeader?> = source.filterNotNull()
        .refreshing({ source, now -> nextHeaderChange(source, now) }) { source, now -> conversationHeader(source, now) }
        .flowOn(Dispatchers.Default)
        .whileShown(viewModelScope, null)

    val timeline: StateFlow<Timeline?> = combine(
        window.state,
        data.reactions.changes(chatId).map { data.reactions.reactions(chatId) }.distinctUntilChanged(),
        source.filterNotNull(),
        header.filterNotNull().map { Permissions(it.closed, it.sendBlock != null) }.distinctUntilChanged(),
    ) { state, reactions, source, permissions -> Input(state.messages, state.hasOlder, reactions, source, permissions) }
        .refreshing({ input, now -> nextTimelineChange(input.messages, memberId, now) }, ::timeline)
        .flowOn(Dispatchers.Default)
        .whileShown(viewModelScope, null)

    val photos = PhotoDesk(chatId, currentUser, container, messenger, viewModelScope, source.filterNotNull()) {
        if (edited.value?.messageId == it) cancelEdit()
    }

    val voices = VoicePlayer(
        context = context,
        scope = viewModelScope,
        find = { id -> data.messages.message(id)?.let { container.downloads.ensure(it) } },
        next = { timeline.value?.voiceAfter(it) },
        onUnavailable = { messenger.toast("Áudio indisponível no momento") },
    )

    val capture = VoiceCapture(
        recorder = VoiceRecorder(context),
        scope = container.scope,
        vibrate = { vibrateLightly(context) },
        onFailure = { messenger.alert("Não foi possível gravar", "O microfone pode estar em uso por outro aplicativo.") },
        onRecorded = ::sendVoice,
    )

    suspend fun awaitRemoval() = source.filterNotNull().awaitRemoval()

    init {
        viewModelScope.launch {
            container.foreground.collect { shown ->
                if (shown) return@collect
                voices.pause()
                capture.release(discard = true)
            }
        }
        viewModelScope.launch { container.sync.follow(chatId) }
        viewModelScope.launch {
            outbox.refusedEdits.collect { refused ->
                if (refused.chatId != chatId) return@collect
                messenger.alert("Não foi possível editar", "O servidor recusou a alteração desta mensagem.")
                if (draft.text.isBlank() && edited.value == null) draft.setTextAndPlaceCursorAtEnd(refused.body)
            }
        }
        if (messageId != null) open(messageId)
    }

    fun open(messageId: String) {
        viewModelScope.launch {
            timeline.filterNotNull().first()
            val found = withTimeoutOrNull(REVEAL_TIMEOUT) {
                data.messages.changes(chatId).first { window.reveal(messageId) }
            }
            if (found != null) target.value = messageId
        }
    }

    suspend fun markRead() = timeline.map { it?.lastSentAt }.distinctUntilChanged().collectLatest { sentAt ->
        if (sentAt == null) return@collectLatest
        delay(READ_DELAY)
        outbox.read(chatId, memberId, sentAt)
    }

    fun loadOlder() {
        viewModelScope.launch { window.loadOlder() }
    }

    fun jumpTo(messageId: String) {
        viewModelScope.launch {
            if (window.reveal(messageId)) target.value = messageId else messenger.toast("Mensagem original indisponível neste aparelho")
        }
    }

    fun jumped(messageId: String) {
        target.compareAndSet(messageId, null)
    }

    fun submit() {
        val text = draft.text.toString().trim()
        if (text.isEmpty()) return
        val target = edited.value
        if (target == null) send(text) else saveEdit(target, text)
    }

    fun startReply(row: ConversationRow.Bubble) {
        viewModelScope.launch {
            val message = data.messages.message(row.messageId)?.takeUnless { it.isDeleted } ?: return@launch
            if (edited.value != null) cancelEdit()
            replying.value = source.value?.let { snapshotOf(message, it) }
        }
    }

    fun cancelReply() {
        replying.value = null
    }

    fun startEdit(messageId: String) {
        viewModelScope.launch {
            val message = data.messages.message(messageId)?.takeUnless { it.isDeleted } ?: return@launch
            if (edited.value == null) savedDraft = draft.text.toString()
            replying.value = null
            edited.value = EditTarget(message.id, message.content, message.createdAt)
            draft.setTextAndPlaceCursorAtEnd(message.content)
        }
    }

    fun cancelEdit() {
        if (edited.value == null) return
        edited.value = null
        draft.setTextAndPlaceCursorAtEnd(savedDraft)
        savedDraft = ""
    }

    fun delete(messageId: String) = photos.delete(messageId)

    fun react(row: ConversationRow.Bubble, emoji: String) {
        val own = row.reactions.firstOrNull { it.userId == memberId }?.emoji
        container.scope.launch { outbox.react(chatId, row.messageId, memberId, emoji.takeIf { it != own }) }
    }

    fun removeReaction(messageId: String) {
        container.scope.launch { outbox.react(chatId, messageId, memberId, null) }
    }

    fun retry(messageId: String) {
        container.scope.launch { outbox.retry(messageId) }
    }

    fun nameOf(id: String): String = source.value?.members?.get(id)?.name ?: "Participante"

    fun download(messageId: String) = container.downloads.enqueue(listOf(messageId))

    fun record() {
        voices.pause()
        capture.press()
    }

    fun openPhoto(uri: Uri, onRead: () -> Unit = {}) {
        discardPhoto()
        chosenPhoto.value = PhotoDraft()
        opening = viewModelScope.launch {
            try {
                chosenPhoto.value = PhotoDraft(processor.open(uri))
            } catch (_: IOException) {
                chosenPhoto.value = null
                messenger.alert("Não foi possível abrir a imagem", "Tente escolher a imagem novamente.")
            } finally {
                onRead()
            }
        }
    }

    fun editPhoto(edits: ImageEdits) = chosenPhoto.update { it?.copy(edits = edits) }

    fun discardPhoto() {
        val draft = chosenPhoto.value ?: return
        if (draft.sending) return
        opening?.cancel()
        chosenPhoto.value = null
        draft.image?.let(processor::discard)
    }

    fun sendPhoto() {
        val draft = chosenPhoto.value ?: return
        val image = draft.image ?: return
        if (draft.sending) return
        chosenPhoto.value = draft.copy(sending = true)
        val reply = replying.value
        container.scope.launch {
            val id = UUID.randomUUID().toString()
            val target = File(data.media.chatDirectory(MediaKind.IMAGE, chatId), "$id.jpg")
            try {
                val size = processor.render(image, draft.edits, target)
                outbox.send(imageMessage(id, chatId, memberId, target, size.width.toInt(), size.height.toInt(), reply))
                replying.compareAndSet(reply, null)
                chosenPhoto.value = null
                processor.discard(image)
                container.gallery.save(target)
            } catch (_: IOException) {
                target.delete()
                chosenPhoto.value = draft
                messenger.alert("Não foi possível enviar", "Tente novamente.")
            }
        }
    }

    override fun onCleared() {
        voices.release()
        capture.release(discard = true)
        discardPhoto()
    }

    private suspend fun sendVoice(recording: Recording) {
        val reply = replying.value
        val id = UUID.randomUUID().toString()
        val target = File(data.media.chatDirectory(MediaKind.AUDIO, chatId), "$id.m4a")
        try {
            withContext(Dispatchers.IO) {
                recording.file.copyTo(target)
                recording.file.delete()
            }
        } catch (_: IOException) {
            target.delete()
            messenger.alert("Não foi possível enviar", "Tente gravar novamente.")
            return
        }
        val audio = AudioAttachment(null, target.path, recording.millis / 1_000.0)
        outbox.send(
            Message(id, chatId, memberId, MessageType.AUDIO, System.currentTimeMillis(), audio = audio, replyTo = reply),
        )
        replying.compareAndSet(reply, null)
    }

    fun export() = tools.export(chatId)

    fun clear() = tools.clear(chatId)

    private fun send(text: String) {
        val message = Message(
            id = UUID.randomUUID().toString(),
            chatId = chatId,
            senderId = memberId,
            type = MessageType.TEXT,
            createdAt = System.currentTimeMillis(),
            content = text,
            replyTo = replying.value,
        )
        draft.clearText()
        replying.value = null
        container.scope.launch { outbox.send(message) }
    }

    private fun saveEdit(target: EditTarget, text: String) {
        if (text == target.original) return cancelEdit()
        if (System.currentTimeMillis() - target.createdAt > MODIFY_WINDOW) {
            edited.value = null
            savedDraft = ""
            messenger.alert(
                "Não foi possível editar",
                "Mensagens só podem ser editadas até 1 hora depois de enviadas. O texto continua no campo.",
            )
            return
        }
        cancelEdit()
        container.scope.launch { outbox.edit(target.messageId, text) }
    }

    private class Input(
        val messages: List<Message>,
        val hasOlder: Boolean,
        val reactions: Map<String, List<Reaction>>,
        val source: ConversationSource,
        val permissions: Permissions,
    )

    private fun timeline(input: Input, now: Long) = Timeline(
        rows = buildRows(input.messages, input.reactions, input.source, input.permissions.closed, input.permissions.blocked, now),
        today = now.toLocalTime().toLocalDate(),
        hasOlder = input.hasOlder,
        lastSentAt = input.messages.firstOrNull { it.status == MessageStatus.SENT }?.createdAt,
    )
}
