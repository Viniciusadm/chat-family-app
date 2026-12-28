package com.archieapps.chatapp

import com.archieapps.chatapp.core.database.SqlConnection
import com.archieapps.chatapp.core.database.SqlRow
import com.archieapps.chatapp.core.database.first
import com.archieapps.chatapp.core.database.list
import com.archieapps.chatapp.core.database.schema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

class JdbcSyncTest : SyncTests() {
    override fun connect(): SqlConnection = JdbcConnection()
}

class JdbcRepositoryTest : RepositoryTests() {
    override fun connect(): SqlConnection = JdbcConnection()

    @Test
    fun runsOnTheOldestSupportedSqlite() = JdbcConnection().use { connection ->
        assertEquals("3.18.0", connection.first("SELECT sqlite_version() AS version") { it.text("version") })
    }

    @Test
    fun usesIndexesOnTheHotPaths() = JdbcConnection().use { connection ->
        fun plan(sql: String) = connection.list("EXPLAIN QUERY PLAN $sql") { it.text("detail") }.joinToString()
        val undecrypted = "type = 'text' AND body IS NULL AND ciphertext IS NOT NULL AND iv IS NOT NULL AND is_deleted = 0"
        val expected = mapOf(
            "SELECT * FROM messages WHERE chat_id = 'c' ORDER BY created_at DESC, id DESC LIMIT 50" to "messages_timeline",
            "SELECT COUNT(*) FROM messages WHERE chat_id = 'c' AND $undecrypted" to "messages_undecrypted",
            "SELECT * FROM messages WHERE status <> 'sent' AND type = 'text' AND is_deleted = 0 ORDER BY created_at, id" to "messages_unsent",
            "SELECT * FROM messages WHERE pending_op IS NOT NULL AND status = 'sent' ORDER BY updated_at, id" to "messages_pending_op",
            "SELECT * FROM messages WHERE reply_id = 'a' AND reply_preview IS NOT NULL" to "messages_replies",
        )
        for ((sql, index) in expected) assertTrue("$index: ${plan(sql)}", index in plan(sql))
        assertTrue(plan(expected.keys.first()), "TEMP B-TREE" !in plan(expected.keys.first()))
    }
}

class JdbcConnection : SqlConnection {
    private val connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    init {
        schema.forEach { sql -> connection.createStatement().use { it.executeUpdate(sql) } }
    }

    private fun PreparedStatement.bind(args: Array<out Any?>) = apply {
        args.forEachIndexed { index, value -> setObject(index + 1, if (value is Boolean) (if (value) 1 else 0) else value) }
    }

    @Synchronized
    override fun execute(sql: String, vararg args: Any?): Int =
        connection.prepareStatement(sql).use { it.bind(args).executeUpdate() }

    @Synchronized
    override fun forEach(sql: String, vararg args: Any?, action: (SqlRow) -> Unit) {
        connection.prepareStatement(sql).use { statement ->
            statement.bind(args).executeQuery().use { result ->
                val row = ResultRow(result)
                while (result.next()) action(row)
            }
        }
    }

    @Synchronized
    override fun <T> transaction(block: () -> T): T {
        connection.autoCommit = false
        try {
            return block().also { connection.commit() }
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = true
        }
    }

    @Synchronized
    override fun close() = connection.close()
}

private class ResultRow(private val result: ResultSet) : SqlRow {
    override fun textOrNull(column: String): String? = result.getString(column)
    override fun longOrNull(column: String): Long? = result.getLong(column).takeUnless { result.wasNull() }
    override fun doubleOrNull(column: String): Double? = result.getDouble(column).takeUnless { result.wasNull() }
}
