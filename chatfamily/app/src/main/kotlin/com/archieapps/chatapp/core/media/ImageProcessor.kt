package com.archieapps.chatapp.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val PREVIEW_SIDE = 1_600
private const val MAX_DECODED_SIDE = 4_096
private const val FULL_QUALITY = 82

const val PHOTO_SIDE = 1_600

class PickedImage(val file: File, val preview: Bitmap, val size: Extent)

class ImageProcessor(private val context: Context, private val images: ImageLoader) {
    private val folder = File(context.cacheDir, "picked")

    suspend fun open(source: Uri): PickedImage = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val file = File.createTempFile("photo", null, folder)
        try {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("Unreadable image")
            input.use { from -> file.outputStream().use(from::copyTo) }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val preview = decode(file, PREVIEW_SIDE, hardware = true)
            val longest = maxOf(bounds.outWidth, bounds.outHeight, preview.width, preview.height)
            val scale = longest.toFloat() / maxOf(preview.width, preview.height)
            PickedImage(file, preview, Extent(preview.width * scale, preview.height * scale))
        } catch (error: Exception) {
            file.delete()
            throw if (error is SecurityException) IOException(error) else error
        }
    }

    suspend fun render(
        image: PickedImage,
        edits: ImageEdits,
        target: File,
        maxSide: Int = PHOTO_SIDE,
        quality: Int = FULL_QUALITY,
    ): Extent = withContext(Dispatchers.IO) {
        val decoded = decode(image.file, decodeSide(image.size, edits, maxSide, MAX_DECODED_SIDE), hardware = false)
        val result = decoded.edited(edits, maxSide)
        val partial = File(target.path + ".part")
        target.parentFile?.mkdirs()
        try {
            partial.outputStream().use {
                if (!result.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw IOException("Image not encoded")
            }
            if (!partial.renameTo(target)) throw IOException("Image not saved")
        } finally {
            partial.delete()
        }
        Extent(result.width.toFloat(), result.height.toFloat())
    }

    fun discard(image: PickedImage) {
        image.file.delete()
    }

    private suspend fun decode(file: File, side: Int, hardware: Boolean): Bitmap {
        val request = ImageRequest.Builder(context)
            .data(file)
            .size(side, side)
            .scale(Scale.FIT)
            .precision(Precision.INEXACT)
            .allowHardware(hardware)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = images.execute(request) as? SuccessResult ?: throw IOException("Unreadable image")
        return result.image.toBitmap()
    }
}

private fun Bitmap.edited(edits: ImageEdits, maxSide: Int): Bitmap {
    val turned = Extent(width.toFloat(), height.toFloat()).rotated(edits.rotation)
    val crop = edits.crop.toPixels(turned.width.toInt(), turned.height.toInt())
    val scale = minOf(1f, maxSide.toFloat() / maxOf(crop.width, crop.height))
    if (edits.isEmpty && scale == 1f) return this
    val result = Bitmap.createBitmap(
        (crop.width * scale).toInt().coerceAtLeast(1),
        (crop.height * scale).toInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888,
    )
    val matrix = Matrix().apply {
        postTranslate(-width / 2f, -height / 2f)
        postRotate(edits.rotation.toFloat())
        if (edits.flipped) postScale(-1f, 1f)
        postTranslate(turned.width / 2 - crop.x, turned.height / 2 - crop.y)
        postScale(scale, scale)
    }
    Canvas(result).drawBitmap(this, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return result
}
