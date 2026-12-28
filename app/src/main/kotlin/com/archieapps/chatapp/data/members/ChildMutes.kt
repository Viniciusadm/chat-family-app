package com.archieapps.chatapp.data.members

import com.archieapps.chatapp.core.time.formatClockTime
import com.archieapps.chatapp.core.time.toLocalTime
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

enum class MuteScope(val value: String) { DIRECT("direct"), ALL("all") }

data class ChildMute(val childId: String, val mutedById: String, val scope: MuteScope, val expiresAt: Long)

fun findGeneralMute(mutes: List<ChildMute>, childId: String, now: Long): ChildMute? =
    mutes.filter { it.expiresAt > now && it.childId == childId && it.scope == MuteScope.ALL }.maxByOrNull { it.expiresAt }

fun findDirectMute(mutes: List<ChildMute>, childId: String, adultId: String, now: Long): ChildMute? =
    mutes.filter {
        it.expiresAt > now && it.childId == childId && it.mutedById == adultId && it.scope == MuteScope.DIRECT
    }.maxByOrNull { it.expiresAt }

fun childSendBlock(
    mutes: List<ChildMute>,
    childId: String,
    isGroup: Boolean,
    participants: List<String>,
    now: Long,
): ChildMute? {
    findGeneralMute(mutes, childId, now)?.let { return it }
    if (isGroup) return null
    val other = participants.firstOrNull { it != childId } ?: return null
    return findDirectMute(mutes, childId, other, now)
}

fun muteLabel(mutes: List<ChildMute>, childId: String, adultId: String?, now: Long, zone: ZoneId = ZoneId.systemDefault()): String? {
    val today = now.toLocalTime(zone).toLocalDate()
    findGeneralMute(mutes, childId, now)?.let { return "Silêncio geral até ${formatMuteUntil(it.expiresAt.toLocalTime(zone), today)}" }
    val direct = adultId?.let { findDirectMute(mutes, childId, it, now) } ?: return null
    return "Silêncio para você até ${formatMuteUntil(direct.expiresAt.toLocalTime(zone), today)}"
}

fun nextExpiry(mutes: List<ChildMute>, now: Long): Long? = mutes.map { it.expiresAt }.filter { it > now }.minOrNull()

fun formatMuteUntil(expiresAt: ZonedDateTime, today: LocalDate): String {
    val time = formatClockTime(expiresAt)
    return if (expiresAt.toLocalDate() == today) time else "amanhã $time"
}
