package com.archieapps.chatapp.core.storage

import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

enum class MediaKind(val directory: String) { IMAGE("image-cache"), AUDIO("audio-cache") }

class MediaStorage(private val root: File) {
    private val photos = File(root, "photo-cache")
    private val exports = File(root, "exports")

    fun chatDirectory(kind: MediaKind, chatId: String): File = File(File(root, kind.directory), folderName(chatId))

    fun newExport(chatId: String, name: String): File {
        exports.deleteRecursively()
        return File(File(exports, folderName(chatId)).apply { mkdirs() }, name)
    }

    fun photo(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(photos, digest.joinToString("") { "%02x".format(it) })
    }

    fun trimPhotos() {
        val stored = photos.listFiles { file -> !file.name.endsWith(".part") } ?: return
        if (stored.size <= MAX_PHOTOS) return
        stored.sortedBy(File::lastModified).take(stored.size - MAX_PHOTOS).forEach(File::delete)
    }

    fun chatSize(chatId: String): Long = MediaKind.entries.sumOf { kind ->
        chatDirectory(kind, chatId).walkBottomUp().filter(File::isFile).sumOf(File::length)
    }

    fun deleteChat(chatId: String) {
        MediaKind.entries.forEach { chatDirectory(it, chatId).deleteRecursively() }
        File(exports, folderName(chatId)).deleteRecursively()
    }

    fun deleteFiles(paths: Collection<String>) {
        val roots = MediaKind.entries.map { File(root, it.directory).canonicalFile }
        paths.map { File(it).canonicalFile }.filter { file -> roots.any(file::startsWith) }.forEach(File::delete)
    }

    fun deleteAll() {
        MediaKind.entries.forEach { File(root, it.directory).deleteRecursively() }
        photos.deleteRecursively()
        exports.deleteRecursively()
    }

    private fun folderName(chatId: String): String = URLEncoder.encode(chatId, "UTF-8").replace(".", "%2E")

    private companion object {
        const val MAX_PHOTOS = 200
    }
}
