package net.ruippeixotog.metaportalhome.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

fun JsonObject.str(key: String): String? = this[key].text()

fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.arr(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())

fun JsonObject.strings(key: String): List<String> = arr(key).mapNotNull { it.text() }
