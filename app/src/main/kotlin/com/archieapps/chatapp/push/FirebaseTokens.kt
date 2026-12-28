package com.archieapps.chatapp.push

import android.content.Context
import com.archieapps.chatapp.data.push.PushTokens
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class FirebaseTokens(private val context: Context) : PushTokens {
    override suspend fun current(): String? {
        if (FirebaseApp.getApps(context).isEmpty()) return null
        return suspendCancellableCoroutine { waiting ->
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                waiting.resume(if (task.isSuccessful) task.result else null)
            }
        }
    }
}
