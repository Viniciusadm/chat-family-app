package com.archieapps.chatapp.app

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.network.ApiClient
import com.archieapps.chatapp.core.network.TokenStore
import com.archieapps.chatapp.core.network.createHttpClient
import com.archieapps.chatapp.core.realtime.RealtimeClient
import com.archieapps.chatapp.core.realtime.RealtimeTiming
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.admin.Administration
import com.archieapps.chatapp.data.keys.KeyBackup
import com.archieapps.chatapp.data.keys.KeyExchange
import com.archieapps.chatapp.data.media.Gallery
import com.archieapps.chatapp.data.media.MediaDownloads
import com.archieapps.chatapp.data.media.PhotoFiles
import com.archieapps.chatapp.data.push.PushPreviews
import com.archieapps.chatapp.data.push.PushRegistration
import com.archieapps.chatapp.data.push.PushTokens
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.session.ProfilePhotos
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.data.sync.ChatSync
import com.archieapps.chatapp.data.sync.Outbox
import com.archieapps.chatapp.data.sync.RetryTiming
import com.archieapps.chatapp.data.sync.SyncCoordinator
import com.archieapps.chatapp.data.sync.SyncEngine
import com.archieapps.chatapp.data.sync.SyncTiming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class Endpoints(val api: String, val realtime: String)

class AppContainer(
    endpoints: Endpoints,
    database: AppDatabase,
    secrets: SecretStore,
    media: MediaStorage,
    val online: StateFlow<Boolean>,
    val foreground: StateFlow<Boolean>,
    val scope: CoroutineScope,
    val gallery: Gallery = Gallery { false },
    pushTokens: PushTokens = PushTokens { null },
    realtimeTiming: RealtimeTiming = RealtimeTiming(),
    retryTiming: RetryTiming = RetryTiming(),
    syncTiming: SyncTiming = SyncTiming(),
) {
    private val http = createHttpClient()
    private val tokens = TokenStore(secrets)
    private val client = ApiClient(endpoints.api, http, tokens, scope)
    private val api = Api(client)

    val data = DataLayer(database, secrets, media)
    val session = SessionManager(client, api, tokens, data.sessions, data.keys, data.wiper, scope)
    val keyExchange = KeyExchange(api, data.keys, data.messages)
    val keyBackup = KeyBackup(api, data.keys, keyExchange, scope)
    val downloads = MediaDownloads(client, data.messages, media, scope, gallery) {
        (session.state.value as? SessionState.SignedIn)?.session?.user?.id
    }
    val chatSync = ChatSync(api, data.chats, data.messages, keyExchange, downloads)
    val profilePhotos = ProfilePhotos(api, session)
    val photoFiles = PhotoFiles(client, media)
    val outbox = Outbox(api, data, keyExchange, retryTiming)
    val sync = SyncEngine(api, data, session, keyExchange, downloads, chatSync, outbox, online)

    val administration = Administration(api, data, session, keyExchange, sync)

    val pushPreviews = PushPreviews(api, data, session, keyExchange)
    val pushRegistration = PushRegistration(api, session, data.syncValues, pushTokens, online, foreground, scope)

    private val realtime = RealtimeClient(http, endpoints.realtime, client, api::events, sync.cursor, sync, realtimeTiming)
    private val coordinator = SyncCoordinator(session, outbox, realtime, online, foreground, scope, syncTiming)

    fun start() {
        keyExchange.onKeySaved = keyBackup::enqueue
        session.finishWork = keyBackup::awaitIdle
        session.stopWork = {
            keyBackup.reset()
            coordinator.awaitIdle()
            downloads.reset()
            chatSync.reset()
            keyExchange.reset()
            sync.reset()
        }
        downloads.start()
        coordinator.start()
        pushRegistration.start()
        session.start()
        scope.launch {
            combine(session.state, online) { state, connected -> (state as? SessionState.SignedIn)?.takeIf { connected && it.canRestore } }
                .map { it?.session?.authUserId }
                .distinctUntilChanged()
                .collectLatest { if (it != null) keyBackup.refresh() }
        }
    }

    private val SessionState.SignedIn.canRestore: Boolean
        get() = verified && session.deviceApproved == true && session.user.role == UserRole.ADULT
}
