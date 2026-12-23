package net.ruippeixotog.metaportalhome.core

import kotlinx.serialization.json.*

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

val emptyObject = JsonObject(emptyMap())

fun parseObject(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

fun JsonObject.str(key: String): String? = this[key].text()

fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

/** Whether [key] is there and true. */
fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.arr(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())

/** The objects in a list, without anything else it holds. */
fun JsonObject.objects(key: String): List<JsonObject> = arr(key).filterIsInstance<JsonObject>()

fun JsonObject.strings(key: String): List<String> = arr(key).mapNotNull { it.text() }
