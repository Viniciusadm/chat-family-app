package com.archieapps.chatapp.data.messages

import java.text.Normalizer
import java.util.Locale

private val spacingDiacritics = intArrayOf(0x5E, 0x60, 0xA8, 0xAF, 0xB4, 0xB7, 0xB8)

fun normalize(input: String): String = normalize(input, null)

internal class NormalizedText(val text: String, private val offsets: IntArray, private val sourceLength: Int) {
    fun sourceIndex(index: Int): Int = if (index < text.length) offsets[index] else sourceLength
}

internal fun normalizeWithOffsets(input: String): NormalizedText {
    val offsets = ArrayList<Int>(input.length)
    val text = normalize(input, offsets)
    return NormalizedText(text, offsets.toIntArray(), input.length)
}

private fun normalize(input: String, offsets: MutableList<Int>?): String {
    val output = StringBuilder(input.length)
    var index = 0
    while (index < input.length) {
        val char = input[index]
        if (char.code < 0x80) {
            if (char != '^' && char != '`') {
                output.append(char.lowercaseChar())
                offsets?.add(index)
            }
            index++
            continue
        }
        val codePoint = input.codePointAt(index)
        val size = Character.charCount(codePoint)
        val lowered = input.substring(index, index + size).lowercase(Locale.ROOT)
        val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
        var position = 0
        while (position < decomposed.length) {
            val part = decomposed.codePointAt(position)
            val partSize = Character.charCount(part)
            if (!isDiacritic(part)) {
                output.appendCodePoint(part)
                if (offsets != null) repeat(partSize) { offsets.add(index) }
            }
            position += partSize
        }
        index += size
    }
    return output.toString()
}

private fun isDiacritic(codePoint: Int): Boolean = when (codePoint) {
    in 0xFE00..0xFE0F, in 0xE0100..0xE01EF -> false
    in 0x1F3FB..0x1F3FF -> true
    in spacingDiacritics -> true
    else -> Character.getType(codePoint) == Character.NON_SPACING_MARK.toInt()
}

internal fun splitWords(text: String): List<String> {
    val words = ArrayList<String>()
    var start = -1
    for (index in text.indices) {
        if (text[index].isWhitespace()) {
            if (start >= 0) words.add(text.substring(start, index))
            start = -1
        } else if (start < 0) {
            start = index
        }
    }
    if (start >= 0) words.add(text.substring(start))
    return words
}

internal fun String.safeCut(index: Int): Int =
    if (index in 1 until length && this[index].isLowSurrogate() && this[index - 1].isHighSurrogate()) index - 1 else index
