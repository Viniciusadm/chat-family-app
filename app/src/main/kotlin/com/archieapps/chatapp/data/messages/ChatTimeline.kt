package com.archieapps.chatapp.data.messages

import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.Message
import java.time.LocalDate
import java.time.ZoneId

sealed interface TimelineItem {
    val key: String
    val day: LocalDate

    data class Entry(val message: Message, override val day: LocalDate) : TimelineItem {
        override val key: String get() = message.id
    }

    data class DaySeparator(override val day: LocalDate) : TimelineItem {
        override val key: String get() = "separator-$day"
    }
}

fun buildTimeline(newestFirst: List<Message>, zone: ZoneId = ZoneId.systemDefault()): List<TimelineItem> {
    val items = ArrayList<TimelineItem>(newestFirst.size + 8)
    var previous: LocalDate? = null
    for (message in newestFirst) {
        val day = message.createdAt.toLocalTime(zone).toLocalDate()
        if (previous != null && previous != day) items.add(TimelineItem.DaySeparator(previous))
        items.add(TimelineItem.Entry(message, day))
        previous = day
    }
    if (previous != null) items.add(TimelineItem.DaySeparator(previous))
    return items
}
