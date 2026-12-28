package com.archieapps.chatapp.core.database

interface SqlRow {
    fun textOrNull(column: String): String?
    fun longOrNull(column: String): Long?
    fun doubleOrNull(column: String): Double?

    fun text(column: String): String = checkNotNull(textOrNull(column)) { "$column is null" }
    fun long(column: String): Long = checkNotNull(longOrNull(column)) { "$column is null" }
    fun intOrNull(column: String): Int? = longOrNull(column)?.toInt()
    fun int(column: String): Int = long(column).toInt()
    fun flag(column: String): Boolean = longOrNull(column) == 1L
}

interface SqlConnection : AutoCloseable {
    fun execute(sql: String, vararg args: Any?): Int
    fun forEach(sql: String, vararg args: Any?, action: (SqlRow) -> Unit)
    fun <T> transaction(block: () -> T): T
}

inline fun <T> SqlConnection.list(sql: String, vararg args: Any?, crossinline map: (SqlRow) -> T): List<T> {
    val result = ArrayList<T>()
    forEach(sql, *args) { result.add(map(it)) }
    return result
}

inline fun <T> SqlConnection.first(sql: String, vararg args: Any?, crossinline map: (SqlRow) -> T): T? =
    list(sql, *args, map = map).firstOrNull()

fun SqlConnection.exists(sql: String, vararg args: Any?): Boolean = first(sql, *args) { true } ?: false
