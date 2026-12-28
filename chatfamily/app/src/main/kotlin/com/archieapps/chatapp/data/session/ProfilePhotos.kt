package com.archieapps.chatapp.data.session

import com.archieapps.chatapp.data.remote.Api
import java.io.File

class ProfilePhotos(private val api: Api, private val session: SessionManager) {
    suspend fun upload(file: File) {
        val saved = api.uploadProfilePhoto(file)
        session.updatePhoto(saved.url, saved.path)
    }

    suspend fun remove() {
        api.deleteProfilePhoto()
        session.updatePhoto(null, null)
    }
}
