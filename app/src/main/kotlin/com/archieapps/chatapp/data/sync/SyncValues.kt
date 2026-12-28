package com.archieapps.chatapp.data.sync

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.first

class SyncValues(private val database: AppDatabase) {
    suspend fun get(name: String): String? =
        database.read { first("SELECT value FROM sync_state WHERE name = ?", name) { it.text("value") } }

    suspend fun put(name: String, value: String) {
        database.write { execute("INSERT OR REPLACE INTO sync_state (name, value) VALUES (?, ?)", name, value) }
    }
}
