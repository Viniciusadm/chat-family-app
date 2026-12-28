package com.archieapps.chatapp.push

import com.archieapps.chatapp.app.ChatApplication
import com.archieapps.chatapp.data.push.IncomingPush
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking

class MessagingService : FirebaseMessagingService() {
    private val app get() = application as ChatApplication

    override fun onNewToken(token: String) = app.container.pushRegistration.renew()

    override fun onMessageReceived(message: RemoteMessage) {
        if (app.container.foreground.value) return
        val push = IncomingPush.from(message.data) ?: return
        val preview = runBlocking { app.container.pushPreviews.preview(push) } ?: return
        if (!app.container.foreground.value) app.notifications.show(preview)
    }
}
