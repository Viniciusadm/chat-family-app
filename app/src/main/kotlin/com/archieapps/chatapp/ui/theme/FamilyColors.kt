package com.archieapps.chatapp.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.map

const val MEMBER_TONES = 8

val LocalFamilyColors = staticCompositionLocalOf { emptyMap<String, Int>() }

fun familyColors(namesById: Map<String, String>): Map<String, Int> {
    val taken = mutableSetOf<Int>()
    return buildMap {
        for ((id, name) in namesById.toSortedMap()) {
            val key = name.trim()
            if (key in this) continue
            val preferred = toneIndex(id)
            val index = (0 until MEMBER_TONES).map { (preferred + it) % MEMBER_TONES }.firstOrNull { it !in taken } ?: preferred
            taken += index
            put(key, index)
        }
    }
}

private fun toneIndex(text: String): Int = text.hashCode().mod(MEMBER_TONES)

@Composable
fun memberTone(name: String): MemberTone {
    val key = name.trim()
    return Theme.colors.members[LocalFamilyColors.current[key] ?: toneIndex(key)]
}
