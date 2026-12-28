package com.archieapps.chatapp.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.media.PickedImage
import com.archieapps.chatapp.core.network.OfflineException
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.members.MemberRepository
import com.archieapps.chatapp.data.session.ProfilePhotos
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.ui.components.Messenger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

private const val PROFILE_SIDE = 1_024
private const val PROFILE_QUALITY = 86

sealed interface ProfileState {
    data object Loading : ProfileState
    data object Missing : ProfileState
    data class Shown(
        val user: AppUser,
        val own: Boolean,
        val online: Boolean,
        val saving: Boolean,
        val leaving: Boolean,
    ) : ProfileState
}

class ProfileViewModel(
    private val memberId: String?,
    private val session: SessionManager,
    private val members: MemberRepository,
    private val photos: ProfilePhotos,
    private val processor: ImageProcessor,
    private val messenger: Messenger,
    private val scope: CoroutineScope,
    online: StateFlow<Boolean>,
) : ViewModel() {
    private val saving = MutableStateFlow(false)
    private val leaving = MutableStateFlow(false)
    private val chosen = MutableStateFlow<PickedImage?>(null)

    val chosenPhoto: StateFlow<PickedImage?> = chosen.asStateFlow()

    val state: StateFlow<ProfileState> = combine(user(), online, saving, leaving) { found, connected, busy, exiting ->
        val (user, own) = found
        if (user == null) ProfileState.Missing else ProfileState.Shown(user, own, connected, busy, exiting)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileState.Loading)

    fun openPhoto(source: Uri) {
        if (saving.value) return
        viewModelScope.launch {
            try {
                chosen.value = processor.open(source)
            } catch (_: IOException) {
                messenger.alert("Não foi possível abrir a imagem", "Tente escolher a imagem novamente.")
            }
        }
    }

    fun discardPhoto() {
        chosen.getAndUpdate { null }?.let(processor::discard)
    }

    fun savePhoto(edits: ImageEdits) {
        val image = chosen.getAndUpdate { null } ?: return
        save("Erro ao salvar foto", "Não foi possível salvar a foto.") {
            val file = File(image.file.path + ".jpg")
            try {
                processor.render(image, edits, file, maxSide = PROFILE_SIDE, quality = PROFILE_QUALITY)
                photos.upload(file)
            } finally {
                file.delete()
                processor.discard(image)
            }
        }
    }

    override fun onCleared() = discardPhoto()

    fun removePhoto() = save("Erro ao remover foto", "Não foi possível remover a foto.", photos::remove)

    fun logout() {
        if (leaving.value) return
        messenger.confirmLogout {
            leaving.value = true
            scope.launch {
                try {
                    session.logout()
                } finally {
                    leaving.value = false
                }
            }
        }
    }

    private fun user(): Flow<Pair<AppUser?, Boolean>> {
        val current = session.state.map { (it as? SessionState.SignedIn)?.session?.user }.filterNotNull()
        if (memberId == null) return current.map { it to true }
        return combine(current, members.changes().map { members.member(memberId)?.user }) { own, member ->
            if (memberId == own.id) own to true else member to false
        }
    }

    private fun save(title: String, failure: String, block: suspend () -> Unit) {
        if (!saving.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                block()
            } catch (error: IOException) {
                messenger.alert(title, if (error is OfflineException) error.message else failure)
            } finally {
                saving.value = false
            }
        }
    }
}
