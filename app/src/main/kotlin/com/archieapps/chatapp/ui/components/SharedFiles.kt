package com.archieapps.chatapp.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

fun sharedUri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

fun newCameraFile(context: Context): File {
    val folder = File(context.cacheDir, "camera").apply { mkdirs() }
    return File.createTempFile("photo", ".jpg", folder)
}

fun shareFile(context: Context, file: File, type: String, title: String? = null): Boolean {
    val uri = sharedUri(context, file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    return try {
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

fun photoClip(context: Context, file: File): ClipData = ClipData.newUri(context.contentResolver, "Imagem", sharedUri(context, file))
