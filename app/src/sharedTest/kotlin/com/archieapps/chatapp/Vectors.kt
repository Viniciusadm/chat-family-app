package com.archieapps.chatapp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object Vectors {
    fun load(name: String): JsonObject {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream(name)) { name }
        return Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }
}

fun JsonElement.string(name: String): String = jsonObject.getValue(name).jsonPrimitive.content

fun JsonElement.jsonObjectAt(name: String): JsonObject = jsonObject.getValue(name).jsonObject

fun JsonElement.jsonArrayAt(name: String): JsonArray = jsonObject.getValue(name).jsonArray
