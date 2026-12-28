package com.archieapps.chatapp.data.members

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.core.database.list
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Member
import com.archieapps.chatapp.data.PendingDevice
import com.archieapps.chatapp.data.UserRole

class MemberRepository(private val database: AppDatabase) {
    fun changes() = database.changes { it.table == Table.MEMBERS || it.table == Table.DEVICES }

    suspend fun members(tenantId: String): List<Member> = database.read {
        list("SELECT * FROM members WHERE tenant_id = ? ORDER BY role, name", tenantId, map = ::toMember)
    }

    suspend fun member(id: String): Member? =
        database.read { first("SELECT * FROM members WHERE id = ?", id, map = ::toMember) }

    suspend fun pendingDevices(tenantId: String): List<PendingDevice> = database.read {
        list("SELECT * FROM pending_devices WHERE tenant_id = ? ORDER BY created_at DESC", tenantId, map = ::toDevice)
    }

    suspend fun replaceMembers(tenantId: String, members: List<Member>) = database.write {
        val stored = list("SELECT * FROM members WHERE tenant_id = ?", tenantId, map = ::toMember)
        if (stored.toSet() == members.toSet()) return@write
        execute("DELETE FROM members WHERE tenant_id = ?", tenantId)
        for ((user, loginCode) in members) {
            execute(
                """
                INSERT OR REPLACE INTO members (id, tenant_id, name, role, login_code, photo_url, photo_path)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                user.id,
                user.tenantId,
                user.name,
                user.role.value,
                loginCode,
                user.photoUrl,
                user.photoPath,
            )
        }
        changed(Table.MEMBERS)
    }

    suspend fun replacePendingDevices(tenantId: String, devices: List<PendingDevice>) = database.write {
        val stored = list("SELECT * FROM pending_devices WHERE tenant_id = ?", tenantId, map = ::toDevice)
        if (stored.toSet() == devices.toSet()) return@write
        execute("DELETE FROM pending_devices WHERE tenant_id = ?", tenantId)
        for (device in devices) {
            execute(
                "INSERT OR REPLACE INTO pending_devices (id, tenant_id, member_id, owner_name, created_at) VALUES (?, ?, ?, ?, ?)",
                device.id,
                tenantId,
                device.memberId,
                device.ownerName,
                device.createdAt,
            )
        }
        changed(Table.DEVICES)
    }

    private fun toMember(row: SqlRow) = Member(
        user = AppUser(
            id = row.text("id"),
            tenantId = row.text("tenant_id"),
            name = row.text("name"),
            role = UserRole.from(row.text("role")),
            photoUrl = row.textOrNull("photo_url"),
            photoPath = row.textOrNull("photo_path"),
        ),
        loginCode = row.textOrNull("login_code"),
    )

    private fun toDevice(row: SqlRow) = PendingDevice(
        id = row.text("id"),
        memberId = row.text("member_id"),
        ownerName = row.text("owner_name"),
        createdAt = row.long("created_at"),
    )
}
