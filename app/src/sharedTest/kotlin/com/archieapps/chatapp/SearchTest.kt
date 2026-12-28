package com.archieapps.chatapp

import com.archieapps.chatapp.data.messages.SearchableMessage
import com.archieapps.chatapp.data.messages.normalize
import com.archieapps.chatapp.data.messages.searchMessages
import com.archieapps.chatapp.data.messages.splitWords
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private fun message(id: String, content: String, createdAt: Long = 0) =
        SearchableMessage(id, "c", "u", content, createdAt)

    private fun ids(messages: List<SearchableMessage>, query: String, limit: Int = 50) =
        searchMessages(messages, query, limit).map { it.message.id }

    private fun highlighted(content: String, query: String): List<String> {
        val snippet = searchMessages(listOf(message("1", content)), query).single().snippet
        return snippet.ranges.map(snippet.text::substring)
    }

    @Test
    fun matchesTheExpoResults() {
        val vectors = Vectors.load("search-vectors.json")
        vectors.getValue("normalize").jsonArray.forEach { assertEquals(it.string("output"), normalize(it.string("input"))) }
        val messages = vectors.getValue("messages").jsonArray.map {
            message(it.string("id"), it.string("content"), it.string("createdAtMs").toLong())
        }
        for (case in vectors.getValue("search").jsonArray) {
            val expected = case.jsonArrayAt("results").map { result ->
                val snippet = result.jsonObjectAt("snippet")
                val ranges = snippet.jsonArrayAt("ranges").map { it.string("start").toInt() until it.string("end").toInt() }
                listOf(result.string("id"), result.string("score").toInt(), snippet.string("text"), ranges)
            }
            val actual = searchMessages(messages, case.string("query")).map {
                listOf(it.message.id, it.score, it.snippet.text, it.snippet.ranges)
            }
            assertEquals(case.string("query"), expected, actual)
        }
    }

    @Test
    fun normalizesAndSplits() {
        assertEquals("acao coracao voce pao", normalize("Ação CORAÇÃO Você Pão"))
        assertEquals("abc 123 !?", normalize("abc 123 !?"))
        assertEquals(listOf("ola", "mundo", "bonito"), splitWords(normalize("  Olá\tMundo \n  Bonito ")))
        assertEquals(emptyList<String>(), splitWords("   "))
    }

    @Test
    fun ignoresBlankQueriesAndEmptyContent() {
        assertEquals(emptyList<String>(), ids(listOf(message("1", "qualquer coisa")), "  "))
        assertEquals(emptyList<String>(), ids(listOf(message("1", "")), "a"))
    }

    @Test
    fun ignoresAccentsAndCase() {
        val messages = listOf(message("1", "Vamos à PADARIA comprar pão"), message("2", "a reuniao foi boa"))
        assertEquals(listOf("1"), ids(messages, "pao"))
        assertEquals(listOf("1"), ids(messages, "Padaria"))
        assertEquals(listOf("2"), ids(messages, "reunião"))
    }

    @Test
    fun acceptsOneTypoOnlyInLongerWords() {
        val messages = listOf(message("1", "vamos ao mercado amanha"))
        for (typo in listOf("mercadi", "mercdo", "mercaddo", "xercado", "mercad")) {
            assertEquals(typo, listOf("1"), ids(messages, typo))
        }
        assertEquals(20, searchMessages(messages, "mercadi").single().score)
        assertEquals(emptyList<String>(), ids(messages, "marcadi"))
        assertEquals(emptyList<String>(), ids(listOf(message("1", "um gato")), "rat"))
    }

    @Test
    fun ranksPhraseThenWholeWordThenNewest() {
        val phrase = listOf(message("scattered", "jantar ficou para depois, bom dia", 200), message("phrase", "bom jantar para todos", 100))
        assertEquals(listOf("phrase", "scattered"), ids(phrase, "bom jantar"))
        val words = listOf(message("partial", "casamento no sábado", 200), message("whole", "a casa está limpa", 100))
        assertEquals(listOf("whole", "partial"), ids(words, "casa"))
        val ties = listOf(message("old", "bolo de chocolate", 1), message("new", "bolo de cenoura", 3), message("mid", "bolo de milho", 2))
        assertEquals(listOf("new", "mid", "old"), ids(ties, "bolo"))
    }

    @Test
    fun keepsOnlyTheBestResults() {
        val messages = List(60) { message("$it", "oi", it.toLong()) }
        assertEquals(listOf("59", "58", "57"), ids(messages, "oi", limit = 3))
        assertEquals(50, ids(messages, "oi").size)
    }

    @Test
    fun highlightsTheOriginalText() {
        assertEquals(listOf("Pão"), highlighted("Comprei Pão hoje", "pao"))
        assertEquals(listOf("bom dia"), highlighted("bom dia família", "bom dia"))
        assertEquals(listOf("mercado"), highlighted("^^ 한국어 cafe\u0301 mercado", "mercado"))
        assertEquals(listOf("cafe\u0301"), highlighted("um cafe\u0301 quente", "café"))
    }

    @Test
    fun windowsLongContent() {
        val content = "a ".repeat(100) + "alvo" + " b".repeat(100)
        val snippet = searchMessages(listOf(message("1", content)), "alvo").single().snippet
        assertTrue(snippet.text.startsWith("…") && snippet.text.endsWith("…"))
        assertEquals("alvo", snippet.text.substring(snippet.ranges.single()))
        val emoji = searchMessages(listOf(message("1", "👍".repeat(61) + "alvo" + "👍".repeat(61))), "alvo").single().snippet
        assertEquals("alvo", emoji.text.substring(emoji.ranges.single()))
        assertEquals(emoji.text, String(emoji.text.toByteArray()))
        assertEquals("vamos ao mercado", searchMessages(listOf(message("1", "vamos ao mercado")), "mercadi").single().snippet.text)
    }
}
