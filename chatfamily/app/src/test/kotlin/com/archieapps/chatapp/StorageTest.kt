package com.archieapps.chatapp

import com.archieapps.chatapp.core.storage.MediaKind
import com.archieapps.chatapp.core.storage.MediaStorage
import com.archieapps.chatapp.core.storage.SecretStore
import com.archieapps.chatapp.core.storage.SecretStoreException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file = MemorySecretFile()
    private val masterKey = FakeMasterKey()
    private val secret = byteArrayOf(1, 2, 3)

    private fun store() = SecretStore(file, masterKey)

    @Test
    fun keepsSecretsSealedAndReadableAfterRestart() {
        store().put("a", secret)
        assertArrayEquals(secret, store().get("a"))
        assertEquals(setOf("a"), store().names())
        assertFalse(file.values.values.any { it.contains("AQID") })
        store().remove(listOf("a"))
        assertNull(store().get("a"))
    }

    @Test
    fun doesNotAcceptASecretStoredUnderAnotherName() {
        store().put("a", secret)
        file.values["secret:b"] = file.values.getValue("secret:a")
        assertNull(store().get("b"))
    }

    @Test
    fun startsOverWhenTheMasterKeyIsLost() {
        store().put("a", secret)
        masterKey.lost = true
        assertNull(store().get("a"))
        masterKey.lost = false
        store().put("b", secret)
        assertEquals(setOf("b"), store().names())
    }

    @Test
    fun keepsSecretsWhenTheKeystoreFailsTemporarily() {
        store().put("a", secret)
        masterKey.failure = SecretStoreException("busy")
        assertThrows(SecretStoreException::class.java) { store().get("a") }
        assertThrows(SecretStoreException::class.java) { store().put("a", byteArrayOf(9)) }
        masterKey.failure = null
        assertArrayEquals(secret, store().get("a"))
    }

    @Test
    fun deletesOnlyFilesInsideTheMediaFolders() {
        val media = MediaStorage(folder.root)
        val cached = File(media.chatDirectory(MediaKind.IMAGE, "chat"), "a.jpg").apply { parentFile!!.mkdirs(); writeText("1234") }
        val outside = folder.newFile("galeria.jpg")
        assertEquals(4, media.chatSize("chat"))
        media.deleteFiles(listOf(outside.path, File(cached.parentFile, "../../../galeria.jpg").path, cached.path))
        assertTrue(outside.exists())
        assertFalse(cached.exists())
        assertEquals(File(folder.root, "image-cache"), media.chatDirectory(MediaKind.IMAGE, "../..").canonicalFile.parentFile)
    }
}
