package com.archieapps.chatapp.data.session

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.data.AppUser
import com.archieapps.chatapp.data.Session
import com.archieapps.chatapp.data.UserRole

class SessionRepository(private val database: AppDatabase, private val now: () -> Long) {
    fun changes() = database.changes { it.table == Table.SESSIONS }

    suspend fun lastSession(): Session? =
        database.read { first("SELECT * FROM sessions ORDER BY updated_at DESC LIMIT 1", map = ::toSession) }

    suspend fun lastApprovedSession(): Session? = database.read {
        first("SELECT * FROM sessions WHERE device_approved = 1 ORDER BY updated_at DESC LIMIT 1", map = ::toSession)
    }

    suspend fun save(session: Session) = database.write {
        val user = session.user
        execute(
            """
            INSERT OR REPLACE INTO sessions (
                auth_user_id, member_id, tenant_id, name, role, device_approved, photo_url, photo_path, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            session.authUserId,
            user.id,
            user.tenantId,
            user.name,
            user.role.value,
            session.deviceApproved,
            user.photoUrl,
            user.photoPath,
            now(),
        )
        changed(Table.SESSIONS)
    }

    suspend fun updateDeviceApproved(authUserId: String, approved: Boolean?) = database.write {
        execute(
            "UPDATE sessions SET device_approved = ?, updated_at = ? WHERE auth_user_id = ?",
            approved,
            now(),
            authUserId,
        )
        changed(Table.SESSIONS)
    }

    suspend fun updatePhoto(authUserId: String, url: String?, path: String?) = database.write {
        execute(
            "UPDATE sessions SET photo_url = ?, photo_path = ?, updated_at = ? WHERE auth_user_id = ?",
            url,
            path,
            now(),
            authUserId,
        )
        changed(Table.SESSIONS)
    }

    suspend fun delete(authUserId: String) = database.write {
        execute("DELETE FROM sessions WHERE auth_user_id = ?", authUserId)
        changed(Table.SESSIONS)
    }

    private fun toSession(row: SqlRow) = Session(
        authUserId = row.text("auth_user_id"),
        user = AppUser(
            id = row.text("member_id"),
            tenantId = row.text("tenant_id"),
            name = row.text("name"),
            role = UserRole.from(row.text("role")),
            photoUrl = row.textOrNull("photo_url"),
            photoPath = row.textOrNull("photo_path"),
        ),
        deviceApproved = row.longOrNull("device_approved")?.let { it == 1L },
    )
}
