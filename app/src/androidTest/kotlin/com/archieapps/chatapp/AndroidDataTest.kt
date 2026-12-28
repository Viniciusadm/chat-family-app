package com.archieapps.chatapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import com.archieapps.chatapp.core.database.AndroidSqlConnection
import com.archieapps.chatapp.core.database.ChatOpenHelper
import com.archieapps.chatapp.core.database.SqlConnection
import com.archieapps.chatapp.core.media.Area
import com.archieapps.chatapp.core.media.Extent
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.storage.KeystoreMasterKey
import com.archieapps.chatapp.core.storage.PreferencesSecretFile
import com.archieapps.chatapp.core.storage.SecretStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.KeyStore

private val context: Context get() = ApplicationProvider.getApplicationContext()

private fun newDatabase(): SqlConnection {
    context.deleteDatabase("test.db")
    return AndroidSqlConnection(ChatOpenHelper(context, "test.db"))
}

class AndroidRepositoryTest : RepositoryTests() {
    override fun connect(): SqlConnection = newDatabase()
}

class AndroidSyncTest : SyncTests() {
    override fun connect(): SqlConnection = newDatabase()
}

class KeystoreSecretsTest {
    private val alias = "test-secrets"

    private fun store() = SecretStore(PreferencesSecretFile(context, alias), KeystoreMasterKey(alias))

    private fun deleteKey() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)

    @After
    fun cleanUp() {
        deleteKey()
        context.deleteSharedPreferences(alias)
    }

    @Test
    fun persistsAcrossInstancesAndRecoversFromALostKey() {
        store().put("a", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), store().get("a"))
        deleteKey()
        assertNull(store().get("a"))
        store().put("b", byteArrayOf(4))
        assertEquals(setOf("b"), store().names())
    }
}

class ImageProcessorTest {
    private val source = File(context.cacheDir, "original.jpg")
    private val target = File(context.cacheDir, "result/edited.jpg")
    private val processor = ImageProcessor(context, ImageLoader(context))
    private val square = Area(0f, 1 / 3f, 1f, 1 / 3f)

    @Before
    fun drawSource() {
        val original = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888)
        Canvas(original).apply {
            drawColor(Color.BLUE)
            drawRect(100f, 0f, 200f, 50f, Paint().apply { color = Color.RED })
            drawRect(100f, 50f, 200f, 100f, Paint().apply { color = Color.GREEN })
        }
        source.outputStream().use { original.compress(Bitmap.CompressFormat.JPEG, 100, it) }
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
    }

    @After
    fun cleanUp() {
        source.delete()
        target.parentFile?.deleteRecursively()
    }

    private fun Bitmap.isGreen(x: Float, y: Float): Boolean {
        val pixel = getPixel((width * x).toInt(), (height * y).toInt())
        val green = Color.green(pixel) > 200 && Color.red(pixel) < 80
        assertTrue(green || (Color.red(pixel) > 200 && Color.green(pixel) < 80))
        return green
    }

    private suspend fun edited(edits: ImageEdits, maxSide: Int = 1_600): Bitmap {
        val image = processor.open(Uri.fromFile(source))
        assertEquals(Extent(100f, 300f), image.size)
        val size = processor.render(image, edits, target, maxSide)
        processor.discard(image)
        assertFalse(image.file.exists())
        val result = BitmapFactory.decodeFile(target.path)
        assertEquals(size, Extent(result.width.toFloat(), result.height.toFloat()))
        return result
    }

    @Test
    fun followsTheCameraOrientation() = runBlocking {
        val result = edited(ImageEdits(crop = square))
        assertEquals(100 to 100, result.width to result.height)
        assertTrue(result.isGreen(0.2f, 0.5f))
        assertFalse(result.isGreen(0.8f, 0.5f))
    }

    @Test
    fun turnsAndMirrorsBeforeCropping() = runBlocking {
        val mirrored = edited(ImageEdits(flipped = true, crop = square))
        assertFalse(mirrored.isGreen(0.2f, 0.5f))
        assertTrue(mirrored.isGreen(0.8f, 0.5f))
        val turned = edited(ImageEdits(rotation = 90, crop = Area(1 / 3f, 0f, 1 / 3f, 1f)))
        assertEquals(100 to 100, turned.width to turned.height)
        assertTrue(turned.isGreen(0.5f, 0.2f))
        assertFalse(turned.isGreen(0.5f, 0.8f))
    }

    @Test
    fun limitsTheLongestSide() = runBlocking {
        val result = edited(ImageEdits(), maxSide = 150)
        assertEquals(50 to 150, result.width to result.height)
        val cropped = edited(ImageEdits(crop = square), maxSide = 50)
        assertEquals(50 to 50, cropped.width to cropped.height)
    }

    @Test
    fun refusesWhatIsNotAnImage() {
        source.writeText("isto não é uma imagem")
        assertThrows(IOException::class.java) { runBlocking { processor.open(Uri.fromFile(source)) } }
    }
}
