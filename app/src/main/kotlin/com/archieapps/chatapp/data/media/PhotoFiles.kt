package com.archieapps.chatapp.data.media

import com.archieapps.chatapp.core.network.ApiClient
import com.archieapps.chatapp.core.storage.MediaStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.absoluteValue

class PhotoFiles(private val client: ApiClient, private val storage: MediaStorage) {
    private val locks = List(8) { Mutex() }

    suspend fun file(url: String): File {
        val target = storage.photo(url)
        return locks[(url.hashCode() % locks.size).absoluteValue].withLock {
            withContext(Dispatchers.IO) {
                if (target.length() == 0L) {
                    client.download(url, target)
                    storage.trimPhotos()
                }
                target
            }
        }
    }
}
