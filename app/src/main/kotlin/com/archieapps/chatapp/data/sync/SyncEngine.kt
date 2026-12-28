package com.archieapps.chatapp.data.sync

import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.core.network.isRefusal
import com.archieapps.chatapp.core.realtime.EventCursor
import com.archieapps.chatapp.core.realtime.RealtimeEvent
import com.archieapps.chatapp.core.realtime.RealtimeHandler
import com.archieapps.chatapp.core.realtime.Refresh
import com.archieapps.chatapp.core.time.parseTimestamp
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.keys.KeyExchange
import com.archieapps.chatapp.data.media.MediaDownloads
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.session.SessionManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

class SyncEngine(
    private val api: Api,
    private val data: DataLayer,
    private val session: SessionManager,
    private val exchange: KeyExchange,
    private val downloads: MediaDownloads,
    private val chatSync: ChatSync,
    private val outbox: Outbox,
    private val online: StateFlow<Boolean>,
) : RealtimeHandler {
    private val openChats = MutableStateFlow<List<String>>(emptyList())
    private val reactionsTurn = Mutex()
    private val mutes = MutableStateFlow<List<ChildMute>>(emptyList())

    val childMutes: StateFlow<List<ChildMute>> = mutes.asStateFlow()

    val cursor: EventCursor = object : EventCursor {
        override suspend fun load(): String? = data.syncValues.get(EVENT_CURSOR)
        override suspend fun save(value: String) = data.syncValues.put(EVENT_CURSOR, value)
    }

    override suspend fun apply(events: List<RealtimeEvent>, refresh: Refresh) {
        val user = session.activeUser() ?: return
        val pending = Work(refresh)
        for (event in events) register(event, user, pending)
        if (refresh != Refresh.NONE) pending.reactions += openChats.value
        val steps = buildList<suspend () -> Unit> {
            add { syncChats(user, pending) }
            if (pending.members) add { refreshMembers(user) }
            if (pending.devices && user.role == UserRole.ADULT) add { refreshDevices(user) }
            if (pending.mutes) add { mutes.value = api.childMutes() }
            for (chatId in pending.reactions.intersect(openChats.value.toSet())) add { refreshReactions(chatId) }
        }
        val failures = coroutineScope { steps.map { async { failureOf(it) } }.awaitAll() }
        if (refresh != Refresh.NONE) {
            downloads.retryFailed()
            failureOf { exchange.resumeDistribution() }
        }
        if (refresh != Refresh.NONE || pending.shares || pending.mutes) outbox.retryRefused()
        failures.firstOrNull { it != null && !it.isRefusal }?.let { throw it }
    }

    suspend fun refreshChats() {
        val user = session.activeUser() ?: return
        syncChats(user, Work(Refresh.CHATS))
    }

    suspend fun refreshFamily() {
        val user = session.activeUser() ?: return
        ignoringNetworkErrors { refreshMembers(user) }
        ignoringNetworkErrors { refreshDevices(user) }
        ignoringNetworkErrors { syncChats(user, Work(Refresh.CHATS)) }
    }

    suspend fun follow(chatId: String) {
        openChats.update { it + chatId }
        try {
            online.collectLatest { connected ->
                if (!connected || session.activeUser() == null) return@collectLatest
                failureOf { chatSync.sync(chatId) }
                failureOf { refreshReactions(chatId) }
                downloads.enqueue(data.messages.missingMedia(chatId, OPEN_CHAT_MEDIA).map { it.id })
            }
        } finally {
            openChats.update { it - chatId }
        }
    }

    suspend fun mute(childId: String, scope: MuteScope) {
        val adult = session.activeUser() ?: return
        val mute = api.muteChild(childId, scope)
        mutes.update { current -> current.filterNot { it.replacedBy(childId, scope, adult.id) } + listOfNotNull(mute) }
    }

    suspend fun unmute(childId: String, scope: MuteScope) {
        val adult = session.activeUser() ?: return
        api.unmuteChild(childId, scope)
        mutes.update { current -> current.filterNot { it.replacedBy(childId, scope, adult.id) } }
    }

    private fun ChildMute.replacedBy(childId: String, scope: MuteScope, adultId: String): Boolean =
        this.childId == childId && this.scope == scope && (scope == MuteScope.ALL || mutedById == adultId)

    fun reset() {
        mutes.value = emptyList()
    }

    private class Work(refresh: Refresh) {
        var chatList = refresh != Refresh.NONE
        val everyChat = refresh == Refresh.EVERYTHING
        var members = refresh != Refresh.NONE
        var devices = refresh != Refresh.NONE
        var mutes = refresh != Refresh.NONE
        var shares = refresh != Refresh.NONE
        val chats = LinkedHashSet<String>()
        val reactions = LinkedHashSet<String>()
    }

    private suspend fun register(event: RealtimeEvent, user: AppUser, pending: Work) {
        val chatId = event.chatId
        when {
            event.type == "chat.read" && chatId != null -> {
                val memberId = event.text("member_id") ?: return
                val readAt = parseTimestamp(event.text("read_up_to")) ?: return
                data.chats.markRead(chatId, memberId, readAt, user.id)
            }
            event.type == "chat.deleted" -> (event.text("chat_id") ?: event.entityId)?.let { data.chats.delete(it) }
            event.type == "chat.created" || event.type == "chat.updated" -> {
                exchange.recipientsChanged(chatId ?: event.entityId)
                pending.chatList = true
            }
            event.type == "member.updated" -> {
                exchange.recipientsChanged(null)
                pending.chatList = true
                pending.members = true
                pending.devices = true
            }
            event.type == "device.updated" -> {
                exchange.devicesChanged()
                pending.devices = true
                if (event.entityId == session.deviceId()) failureOf { session.checkDevice() }
            }
            event.type == "key_share.updated" -> {
                val target = event.text("device_id") ?: event.entityId
                if (target == session.deviceId()) {
                    exchange.invalidateShares()
                    pending.shares = true
                }
            }
            event.type == "child_mute.updated" -> pending.mutes = true
            event.type.startsWith("message.") && chatId != null -> pending.chats.add(chatId)
            event.type.startsWith("reaction.") && chatId != null -> pending.reactions.add(chatId)
        }
    }

    private suspend fun syncChats(user: AppUser, pending: Work) {
        if (pending.shares) pending.chats += exchange.importShares()
        if (pending.chatList || pending.chats.size > MAX_SINGLE_REFRESHES) {
            pending.chats += refreshList(user, pending.everyChat)
            chatSync.syncAll(pending.chats)
            return
        }
        chatSync.syncAll(pending.chats)
        for (chatId in pending.chats) refreshChat(chatId, user)
    }

    private suspend fun refreshList(user: AppUser, everyChat: Boolean): List<String> {
        val remote = api.chats()
        val states = data.messages.syncStates()
        data.chats.replaceRemote(user.tenantId, remote, user.id)
        return remote.filter { chat ->
            val state = states[chat.id]
            val lastMessageAt = parseTimestamp(chat.lastMessageAt) ?: 0
            everyChat || state?.historySyncedAt == null || lastMessageAt > (state.newestMessageAt ?: 0)
        }.sortedByDescending { it.lastMessageAt }.map { it.id }
    }

    private suspend fun refreshChat(chatId: String, user: AppUser) {
        try {
            data.chats.saveRemote(api.chat(chatId), user.id)
        } catch (error: IOException) {
            if (!error.isRefusal) throw error
            data.chats.delete(chatId)
        }
    }

    private suspend fun refreshReactions(chatId: String) = reactionsTurn.withLock {
        data.reactions.replaceRemote(chatId, api.reactions(chatId))
    }

    private suspend fun refreshMembers(user: AppUser) =
        data.members.replaceMembers(user.tenantId, api.members(user.tenantId))

    private suspend fun refreshDevices(user: AppUser) =
        data.members.replacePendingDevices(user.tenantId, api.pendingDevices())

    private companion object {
        const val EVENT_CURSOR = "event-cursor"
        const val MAX_SINGLE_REFRESHES = 3
        const val OPEN_CHAT_MEDIA = 50
    }
}
