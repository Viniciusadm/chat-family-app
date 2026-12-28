package com.archieapps.chatapp.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val brazil: Locale = Locale.forLanguageTag("pt-BR")
private val clock = DateTimeFormatter.ofPattern("HH:mm", brazil)
private val shortDay = DateTimeFormatter.ofPattern("dd/MM", brazil)
private val shortDayYear = DateTimeFormatter.ofPattern("dd/MM/yy", brazil)
private val longDay = DateTimeFormatter.ofPattern("d 'de' MMMM", brazil)
private val longDayYear = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", brazil)
private val separatorDay = DateTimeFormatter.ofPattern("dd 'de' MMMM 'de' yyyy", brazil)

fun Long.toLocalTime(zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime = Instant.ofEpochMilli(this).atZone(zone)

fun formatClockTime(date: ZonedDateTime): String = clock.format(date)

fun formatMessageTime(date: ZonedDateTime, today: LocalDate): String {
    val day = date.toLocalDate()
    return when {
        day == today -> clock.format(date)
        day == today.minusDays(1) -> "Ontem"
        day.year == today.year -> shortDay.format(date)
        else -> shortDayYear.format(date)
    }
}

fun formatViewerTimestamp(date: ZonedDateTime, today: LocalDate): String {
    val day = date.toLocalDate()
    val label = when {
        day == today -> "Hoje"
        day == today.minusDays(1) -> "Ontem"
        day.year == today.year -> longDay.format(date)
        else -> longDayYear.format(date)
    }
    return "$label ${clock.format(date)}"
}

fun formatDayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Hoje"
    today.minusDays(1) -> "Ontem"
    else -> separatorDay.format(day)
}
