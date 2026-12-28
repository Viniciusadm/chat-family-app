package com.archieapps.chatapp.core.media

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import com.archieapps.chatapp.data.media.Gallery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val ALBUM = "ChatFamily"

class DeviceGallery(private val context: Context) : Gallery {
    private val lock = Mutex()

    override suspend fun save(file: File): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToStore(file) else saveToAlbum(file)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToStore(file: File): Boolean {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val folder = "${Environment.DIRECTORY_PICTURES}/$ALBUM/"
        if (find(collection, folder, file.name) != null) return true
        val entry = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, file.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val saved = resolver.insert(collection, entry) ?: return false
        try {
            val output = resolver.openOutputStream(saved) ?: throw IOException("Gallery unavailable")
            output.use { to -> file.inputStream().use { it.copyTo(to) } }
            resolver.update(saved, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return true
        } catch (error: Exception) {
            resolver.delete(saved, null, null)
            throw error
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun find(collection: Uri, folder: String, name: String): Uri? = context.contentResolver.query(
        collection,
        arrayOf(MediaStore.Images.Media._ID),
        "${MediaStore.Images.Media.RELATIVE_PATH} = ? AND ${MediaStore.Images.Media.DISPLAY_NAME} = ?",
        arrayOf(folder, name),
        null,
    )?.use { if (it.moveToFirst()) ContentUris.withAppendedId(collection, it.getLong(0)) else null }

    private fun saveToAlbum(file: File): Boolean {
        if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) return false
        @Suppress("DEPRECATION")
        val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
        album.mkdirs()
        val target = File(album, file.name)
        if (target.length() != file.length()) file.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(file.mimeType), null)
        return true
    }
}

private val File.mimeType: String
    get() = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase()) ?: "image/jpeg"
