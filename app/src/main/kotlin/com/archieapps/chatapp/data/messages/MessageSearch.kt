package com.archieapps.chatapp.data.messages

import java.util.PriorityQueue
import kotlin.math.abs

data class SearchableMessage(
    val id: String,
    val chatId: String,
    val senderId: String,
    val content: String,
    val createdAt: Long,
    val normalizedContent: String = normalize(content),
)

data class SearchSnippet(val text: String, val ranges: List<IntRange>)

data class SearchResult(val message: SearchableMessage, val score: Int, val snippet: SearchSnippet)

const val SEARCH_LIMIT = 50

private const val FALLBACK_CHARS = 120
private const val SNIPPET_CHARS = 80
private const val FUZZY_MIN_CHARS = 4

class MessageSearch(query: String, private val limit: Int = SEARCH_LIMIT) {
    private class Match(val message: SearchableMessage, val score: Int)

    private val phrase = normalize(query.trim())
    private val tokens = splitWords(normalize(query))
    private val order = compareBy<Match>({ it.score }, { it.message.createdAt })
    private val best = PriorityQueue(limit + 1, order)

    val isBlank: Boolean get() = tokens.isEmpty()

    fun offer(message: SearchableMessage) {
        val score = score(message.normalizedContent)
        if (score == 0) return
        best.add(Match(message, score))
        if (best.size > limit) best.poll()
    }

    fun results(): List<SearchResult> =
        best.sortedWith(order.reversed()).map { SearchResult(it.message, it.score, snippet(it.message.content)) }

    private fun score(content: String): Int {
        var score = if (tokens.size > 1 && phrase in content) 1000 else 0
        var words: List<String>? = null
        for (token in tokens) {
            if (token in content) {
                score += if (hasWholeWord(content, token)) 150 else 100
            } else if (token.length >= FUZZY_MIN_CHARS) {
                val candidates = words ?: splitWords(content).also { words = it }
                if (candidates.any { isWithinOneEdit(it, token) }) score += 20
            }
        }
        return score
    }

    private fun snippet(content: String): SearchSnippet {
        val normalized = normalizeWithOffsets(content)
        val terms = if (tokens.size > 1) listOf(phrase) + tokens else tokens
        val match = terms.map(normalized.text::indexOf).firstOrNull { it >= 0 }
        if (match == null) {
            val text = if (content.length > FALLBACK_CHARS) content.take(content.safeCut(FALLBACK_CHARS - 3)) + "…" else content
            return SearchSnippet(text, emptyList())
        }
        val windowStart = maxOf(0, normalized.sourceIndex(match) - SNIPPET_CHARS / 2)
        val start = content.safeCut(windowStart)
        val end = content.safeCut(minOf(content.length, windowStart + SNIPPET_CHARS))
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < content.length) "…" else ""
        val offset = prefix.length - start
        val ranges = terms.flatMap { term -> occurrences(normalized, term) }
            .filter { it.first >= start && it.last < end }
            .map { it.first + offset..it.last + offset }
        return SearchSnippet(prefix + content.substring(start, end) + suffix, mergeRanges(ranges))
    }

    private fun occurrences(text: NormalizedText, term: String): List<IntRange> {
        val result = ArrayList<IntRange>()
        var index = text.text.indexOf(term)
        while (index >= 0) {
            result.add(text.sourceIndex(index) until text.sourceIndex(index + term.length))
            index = text.text.indexOf(term, index + term.length)
        }
        return result
    }
}

fun searchMessages(messages: Iterable<SearchableMessage>, query: String, limit: Int = SEARCH_LIMIT): List<SearchResult> {
    val search = MessageSearch(query, limit)
    if (search.isBlank) return emptyList()
    messages.forEach(search::offer)
    return search.results()
}

private fun mergeRanges(ranges: List<IntRange>): List<IntRange> {
    val merged = ArrayList<IntRange>()
    for (range in ranges.sortedBy { it.first }) {
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last + 1) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
        } else {
            merged.add(range)
        }
    }
    return merged
}

private fun isWordChar(char: Char?): Boolean =
    char != null && (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '_')

private fun hasWholeWord(content: String, token: String): Boolean {
    var index = content.indexOf(token)
    while (index >= 0) {
        val end = index + token.length
        val startsAtBoundary = isWordChar(content.getOrNull(index - 1)) != isWordChar(token.first())
        val endsAtBoundary = isWordChar(content.getOrNull(end)) != isWordChar(token.last())
        if (startsAtBoundary && endsAtBoundary) return true
        index = content.indexOf(token, index + 1)
    }
    return false
}

private fun isWithinOneEdit(first: String, second: String): Boolean {
    if (abs(first.length - second.length) > 1) return false
    val short = if (first.length <= second.length) first else second
    val long = if (first.length <= second.length) second else first
    var start = 0
    while (start < short.length && short[start] == long[start]) start++
    val rest = if (short.length == long.length) start + 1 else start
    return rest > short.length || short.regionMatches(rest, long, start + 1, short.length - rest)
}
