package com.archieapps.chatapp.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.archieapps.chatapp.BuildConfig
import com.archieapps.chatapp.core.database.AndroidSqlConnection
import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.ChatOpenHelper
import com.archieapps.chatapp.core.media.DeviceGallery
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.network.Connectivity
import com.archieapps.chatapp.core.storage.KeystoreMasterKey
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.PreferencesSecretFile
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.push.FirebaseTokens
import com.archieapps.chatapp.push.MessageNotifications
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.createImageLoader
import com.archieapps.chatapp.ui.conversation.ConversationTools
import com.archieapps.chatapp.ui.mute.MuteControl
import com.archieapps.chatapp.ui.theme.ThemeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class ChatApplication : Application() {
    private val foreground = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val container: AppContainer by lazy {
        AppContainer(
            endpoints = Endpoints(BuildConfig.API_BASE_URL, BuildConfig.API_WS_URL),
            database = AppDatabase { AndroidSqlConnection(ChatOpenHelper(this)) },
            secrets = SecretStore(PreferencesSecretFile(this), KeystoreMasterKey()),
            media = MediaStorage(filesDir),
            online = Connectivity(this).online,
            foreground = foreground,
            scope = scope,
            gallery = DeviceGallery(this),
            pushTokens = FirebaseTokens(this),
        )
    }

    val themes by lazy { ThemeStore(this) }
    val messenger = Messenger()
    val notifications by lazy { MessageNotifications(this) }
    val images by lazy { createImageLoader(this, container.photoFiles) }
    val processor by lazy { ImageProcessor(this, images) }
    val conversationTools by lazy { ConversationTools(container, messenger, this) }
    val muteControl by lazy { MuteControl(container.sync, messenger, scope) }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(ForegroundTracker(foreground))
        scope.launch {
            container.start()
            container.session.state.collect { state ->
                when (state) {
                    SessionState.Loading -> Unit
                    is SessionState.SignedOut -> {
                        notifications.cancelAll()
                        images.memoryCache?.clear()
                    }
                    is SessionState.SignedIn -> notifications.createChannel()
                }
            }
        }
    }

    private class ForegroundTracker(private val foreground: MutableStateFlow<Boolean>) : ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            started++
            foreground.value = true
        }

        override fun onActivityStopped(activity: Activity) {
            started--
            foreground.value = started > 0
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
