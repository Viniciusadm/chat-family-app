package com.archieapps.chatapp.data.media

import java.io.File

fun interface Gallery {
    suspend fun save(file: File): Boolean
}
