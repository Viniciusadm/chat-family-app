package com.archieapps.chatapp.data

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.data.chats.ChatRepository
import com.archieapps.chatapp.data.keys.KeyRepository
import com.archieapps.chatapp.data.members.MemberRepository
import com.archieapps.chatapp.data.messages.MessageRepository
import com.archieapps.chatapp.data.reactions.ReactionRepository
import com.archieapps.chatapp.data.session.LocalDataWiper
import com.archieapps.chatapp.data.session.SessionRepository
import com.archieapps.chatapp.data.sync.SyncValues

class DataLayer(
    database: AppDatabase,
    secrets: SecretStore,
    val media: MediaStorage,
    now: () -> Long = System::currentTimeMillis,
) {
    val keys = KeyRepository(secrets, database)
    val sessions = SessionRepository(database, now)
    val members = MemberRepository(database)
    val chats = ChatRepository(database, keys, media)
    val messages = MessageRepository(database, keys, media, now)
    val reactions = ReactionRepository(database)
    val syncValues = SyncValues(database)
    val wiper = LocalDataWiper(database, keys, media)
}
