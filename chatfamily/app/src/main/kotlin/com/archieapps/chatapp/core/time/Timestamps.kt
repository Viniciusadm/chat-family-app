package com.archieapps.chatapp.core.time

import java.time.DateTimeException
import java.time.OffsetDateTime

fun parseTimestamp(value: String?): Long? {
    if (value.isNullOrEmpty()) return null
    return try {
        OffsetDateTime.parse(value).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        null
    }
}
