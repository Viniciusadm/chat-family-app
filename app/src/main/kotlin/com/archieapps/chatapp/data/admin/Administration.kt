package com.archieapps.chatapp.data.admin

import com.archieapps.chatapp.core.network.ignoringNetworkErrors
import com.archieapps.chatapp.data.DataLayer
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.data.keys.KeyExchange
import com.archieapps.chatapp.data.remote.Api
import com.archieapps.chatapp.data.session.SessionManager
import com.archieapps.chatapp.data.sync.SyncEngine
import java.io.File

class Administration(
    private val api: Api,
    private val data: DataLayer,
    private val session: SessionManager,
    private val exchange: KeyExchange,
    private val sync: SyncEngine,
) {
    suspend fun addMember(name: String, role: UserRole) {
        val memberId = api.createMember(name, role)
        sync.refreshFamily()
        offerKeys(memberId)
    }

    suspend fun deleteChild(memberId: String, withChats: Boolean) {
        api.deleteMember(memberId, withChats)
        sync.refreshFamily()
    }

    suspend fun approve(device: PendingDevice) {
        api.approveDevice(device.id)
        exchange.devicesChanged()
        offerKeys(device.memberId)
        sync.refreshFamily()
    }

    suspend fun refuse(deviceId: String) {
        api.refuseDevice(deviceId)
        sync.refreshFamily()
    }

    suspend fun createGroup(name: String, participants: List<String>) = shareGroup(api.createGroup(name, participants))

    suspend fun updateGroup(chatId: String, name: String, participants: List<String>) {
        val tenantId = session.activeUser()?.tenantId ?: return
        val present = api.members(tenantId).mapTo(mutableSetOf()) { it.user.id }
        api.updateGroup(chatId, name, participants.filter { it in present })
        shareGroup(chatId)
    }

    suspend fun deleteGroup(chatId: String) {
        api.deleteChat(chatId)
        data.chats.delete(chatId)
    }

    suspend fun savePhoto(chatId: String, file: File) {
        api.uploadGroupPhoto(chatId, file)
        sync.refreshFamily()
    }

    suspend fun removePhoto(chatId: String) {
        api.deleteGroupPhoto(chatId)
        sync.refreshFamily()
    }

    private suspend fun shareGroup(chatId: String) {
        exchange.recipientsChanged(chatId)
        ignoringNetworkErrors { exchange.offer(listOf(chatId)) }
        sync.refreshFamily()
    }

    private suspend fun offerKeys(memberId: String) {
        val user = session.activeUser() ?: return
        val shared = data.chats.chats(user.tenantId).filter { memberId in it.participants && user.id in it.participants }
        ignoringNetworkErrors { exchange.offer(shared.map { it.id }) }
    }
}
