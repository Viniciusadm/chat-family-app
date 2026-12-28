package com.archieapps.chatapp.core.database

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteProgram

class AndroidSqlConnection(private val helper: SQLiteOpenHelper) : SqlConnection {
    private val database: SQLiteDatabase = helper.writableDatabase

    override fun execute(sql: String, vararg args: Any?): Int = database.compileStatement(sql).use { statement ->
        statement.bind(args)
        statement.executeUpdateDelete()
    }

    override fun forEach(sql: String, vararg args: Any?, action: (SqlRow) -> Unit) {
        val factory = SQLiteDatabase.CursorFactory { _, driver, table, query ->
            query.bind(args)
            android.database.sqlite.SQLiteCursor(driver, table, query)
        }
        database.rawQueryWithFactory(factory, sql, null, "").use { cursor ->
            val row = CursorRow(cursor)
            while (cursor.moveToNext()) action(row)
        }
    }

    override fun <T> transaction(block: () -> T): T {
        database.beginTransactionNonExclusive()
        try {
            val result = block()
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    override fun close() = helper.close()
}

private fun SQLiteProgram.bind(args: Array<out Any?>) {
    args.forEachIndexed { index, value ->
        when (value) {
            null -> bindNull(index + 1)
            is String -> bindString(index + 1, value)
            is Boolean -> bindLong(index + 1, if (value) 1 else 0)
            is Double -> bindDouble(index + 1, value)
            is Number -> bindLong(index + 1, value.toLong())
            else -> error("Unsupported argument ${value::class}")
        }
    }
}

private class CursorRow(private val cursor: Cursor) : SqlRow {
    private val columns = cursor.columnNames.withIndex().associate { (index, name) -> name to index }

    private fun index(column: String): Int = columns.getValue(column)

    override fun textOrNull(column: String): String? = index(column).let { if (cursor.isNull(it)) null else cursor.getString(it) }

    override fun longOrNull(column: String): Long? = index(column).let { if (cursor.isNull(it)) null else cursor.getLong(it) }

    override fun doubleOrNull(column: String): Double? =
        index(column).let { if (cursor.isNull(it)) null else cursor.getDouble(it) }
}

class ChatOpenHelper(context: Context, name: String = DATABASE_NAME) :
    SQLiteOpenHelper(context, name, null, SCHEMA_VERSION) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(database: SQLiteDatabase) = schema.forEach(database::execSQL)

    override fun onUpgrade(database: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("No migration from $oldVersion to $newVersion")

    override fun onOpen(database: SQLiteDatabase) {
        database.execSQL("PRAGMA synchronous = NORMAL")
    }

    private companion object {
        const val DATABASE_NAME = "chat-family.db"
    }
}
