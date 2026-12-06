package com.nfcattendance.app.data.repository

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** Small helpers to read PostgREST JSON. */
internal fun JsonObject.str(key: String): String? {
    val v = this[key] ?: return null
    if (v is JsonNull) return null
    return (v as? JsonPrimitive)?.content ?: v.toString()
}

internal fun JsonObject.reqStr(key: String): String = str(key) ?: error("Missing field $key in server response")

internal fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

internal fun JsonObject.instant(key: String): Instant? = str(key)?.let { parseTimestamp(it) }

internal fun parseTimestamp(value: String): Instant =
    runCatching { OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant() }
        .getOrElse { Instant.parse(value) }

internal fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement.content(): String = jsonPrimitive.content
