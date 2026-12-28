package com.archieapps.chatapp.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.archieapps.chatapp.R
import com.archieapps.chatapp.app.MainActivity
import com.archieapps.chatapp.data.push.MessagePreview

data class ChatTarget(val chatId: String, val messageId: String?)

class MessageNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannel() =
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Mensagens", NotificationManager.IMPORTANCE_HIGH))

    fun show(preview: MessagePreview) {
        createChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(preview.sender)
            .setContentText(preview.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview.body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openChat(preview))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        manager.notify(preview.messageId, NOTIFICATION, notification)
    }

    fun cancelAll() = manager.cancelAll()

    private fun openChat(preview: MessagePreview): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(OPEN_CHAT + preview.messageId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(CHAT_ID, preview.chatId)
            .putExtra(MESSAGE_ID, preview.messageId)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private const val CHANNEL = "messages-v2"
        private const val NOTIFICATION = 1
        private const val OPEN_CHAT = "com.archieapps.chatapp.OPEN_CHAT."
        private const val CHAT_ID = "chatId"
        private const val MESSAGE_ID = "messageId"

        fun targetOf(intent: Intent): ChatTarget? {
            if (intent.action?.startsWith(OPEN_CHAT) != true) return null
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            return ChatTarget(intent.getStringExtra(CHAT_ID) ?: return null, intent.getStringExtra(MESSAGE_ID))
        }
    }
}
