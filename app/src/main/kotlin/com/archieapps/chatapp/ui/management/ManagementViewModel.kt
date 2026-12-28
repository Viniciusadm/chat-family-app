package com.archieapps.chatapp.ui.management

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.chatapp.app.AppContainer
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.time.formatClockTime
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.Chat
import com.archieapps.chatapp.data.Member
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.muteLabel
import com.archieapps.chatapp.data.members.nextExpiry
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.conversation.nextMidnight
import com.archieapps.chatapp.ui.conversation.refreshing
import com.archieapps.chatapp.ui.conversation.signedInUser
import com.archieapps.chatapp.ui.conversation.whileShown
import com.archieapps.chatapp.ui.home.chatDisplayName
import com.archieapps.chatapp.ui.profile.confirmLogout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.ZoneId

@Immutable
data class MemberCard(
    val id: String,
    val name: String,
    val photoUrl: String?,
    val role: UserRole,
    val code: String?,
    val muted: String?,
)

@Immutable
data class DeviceCard(val device: PendingDevice, val detail: String)

@Immutable
data class ChatCard(val chatId: String, val name: String, val photoUrl: String?, val size: Int, val group: GroupTarget?)

@Immutable
data class ManagementState(
    val members: List<MemberCard>,
    val devices: List<DeviceCard>,
    val chats: List<ChatCard>,
    val people: List<Person>,
)

data class Family(
    val memberId: String,
    val members: List<Member>,
    val devices: List<PendingDevice>,
    val chats: List<Chat>,
    val mutes: List<ChildMute>,
)

fun managementState(family: Family, now: Long, zone: ZoneId = ZoneId.systemDefault()): ManagementState {
    val profiles = family.members.associate { it.user.id to it.user }
    return ManagementState(
        members = family.members.map { (user, code) ->
            val muted = if (user.role == UserRole.CHILD) muteLabel(family.mutes, user.id, family.memberId, now, zone) else null
            MemberCard(user.id, user.name, user.photoUrl, user.role, code, muted)
        },
        devices = family.devices.map {
            DeviceCard(it, "${it.id.take(8)}… · ${formatClockTime(it.createdAt.toLocalTime(zone))}")
        },
        chats = family.chats.filter { chat -> chat.isGroup || chat.participants.all { it in profiles } }.map { chat ->
            ChatCard(
                chatId = chat.id,
                name = chatDisplayName(chat, family.memberId, profiles),
                photoUrl = if (chat.isGroup) chat.photoUrl else null,
                size = chat.participants.size,
                group = if (chat.isGroup) GroupTarget(chat.id, chat.name, chat.photoUrl, chat.participants) else null,
            )
        },
        people = family.members.map { Person(it.user.id, it.user.name) },
    )
}

@Stable
class MemberForm {
    val name = TextFieldState()
    var role by mutableStateOf(UserRole.CHILD)
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
}

@Stable
class ChildRemoval(val id: String, val name: String) {
    var withChats by mutableStateOf(false)
    var busy by mutableStateOf(false)
}

class ManagementViewModel(
    private val container: AppContainer,
    processor: ImageProcessor,
    private val messenger: Messenger,
) : ViewModel() {
    private val data = container.data
    private val user = container.signedInUser()
    private val deviceBusy = MutableStateFlow(false)
    private val leaving = MutableStateFlow(false)

    val adultId: String = user.id
    val online: StateFlow<Boolean> = container.online
    val answeringDevice: StateFlow<Boolean> = deviceBusy.asStateFlow()
    val groups = GroupEditor(container.administration, processor, messenger, viewModelScope, container.scope)

    var memberForm by mutableStateOf<MemberForm?>(null)
        private set
    var childRemoval by mutableStateOf<ChildRemoval?>(null)
        private set

    val state: StateFlow<ManagementState?> = combine(
        data.members.changes().map { data.members.members(user.tenantId) }.distinctUntilChanged(),
        data.members.changes().map { data.members.pendingDevices(user.tenantId) }.distinctUntilChanged(),
        data.chats.changes().map { data.chats.chats(user.tenantId) }.distinctUntilChanged(),
        container.sync.childMutes,
    ) { members, devices, chats, mutes -> Family(user.id, members, devices, chats, mutes) }
        .refreshing({ family, now -> minOf(nextExpiry(family.mutes, now) ?: Long.MAX_VALUE, nextMidnight(now)) }) { family, now ->
            managementState(family, now)
        }
        .flowOn(Dispatchers.Default)
        .whileShown(viewModelScope, null)

    init {
        container.scope.launch { container.sync.refreshFamily() }
    }

    fun openMemberForm() {
        memberForm = MemberForm()
    }

    fun closeMemberForm() {
        if (memberForm?.saving != true) memberForm = null
    }

    fun addMember(form: MemberForm) {
        val name = form.name.text.toString().trim()
        if (name.isEmpty() || form.saving) return
        form.saving = true
        form.error = null
        container.scope.launch {
            try {
                container.administration.addMember(name, form.role)
                if (memberForm === form) memberForm = null
            } catch (error: IOException) {
                form.error = failureText(error, "Erro ao criar participante")
            } finally {
                form.saving = false
            }
        }
    }

    fun askChildRemoval(member: MemberCard) {
        childRemoval = ChildRemoval(member.id, member.name)
    }

    fun closeChildRemoval() {
        if (childRemoval?.busy != true) childRemoval = null
    }

    fun removeChild(target: ChildRemoval) {
        if (target.busy) return
        target.busy = true
        container.scope.launch {
            try {
                container.administration.deleteChild(target.id, target.withChats)
                if (childRemoval === target) childRemoval = null
            } catch (error: IOException) {
                messenger.alert("Erro ao apagar", failureText(error, "Não foi possível apagar a criança."))
            } finally {
                target.busy = false
            }
        }
    }

    fun approve(device: PendingDevice) = answer("aprovar") { container.administration.approve(device) }

    fun refuse(device: PendingDevice) = messenger.confirm(
        "Recusar dispositivo?",
        "O dispositivo de ${device.ownerName} não poderá acessar as conversas.",
        "Recusar",
    ) {
        answer("recusar") { container.administration.refuse(device.id) }
    }

    fun codeCopied() = messenger.toast("Código copiado")

    fun logout() = messenger.confirmLogout {
        if (leaving.compareAndSet(expect = false, update = true)) {
            container.scope.launch {
                try {
                    container.session.logout()
                } finally {
                    leaving.value = false
                }
            }
        }
    }

    override fun onCleared() = groups.discardPhoto()

    private fun answer(verb: String, action: suspend () -> Unit) {
        if (!deviceBusy.compareAndSet(expect = false, update = true)) return
        container.scope.launch {
            try {
                action()
            } catch (error: IOException) {
                messenger.alert("Erro ao $verb", failureText(error, "Não foi possível $verb o dispositivo."))
            } finally {
                deviceBusy.value = false
            }
        }
    }
}
