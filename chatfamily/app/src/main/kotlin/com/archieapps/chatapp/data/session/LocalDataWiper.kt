package com.archieapps.chatapp.data.session

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.userTables
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.data.keys.KeyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class LocalDataWiper(
    private val database: AppDatabase,
    private val keys: KeyRepository,
    private val media: MediaStorage,
) {
    suspend fun wipe() = withContext(NonCancellable) {
        try {
            database.write {
                userTables.forEach { execute("DELETE FROM $it") }
                Table.entries.forEach { changed(it) }
            }
        } finally {
            try {
                keys.removeAllConversationKeys()
            } finally {
                withContext(Dispatchers.IO) { media.deleteAll() }
            }
        }
    }
}
