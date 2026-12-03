package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

enum class InventoryBackend(val basePath: String) {
    BUILT_IN("/api/v1/inventory"),
    SPOOLMAN("/api/v1/spoolman/inventory"),
}

sealed class BambuddyApiException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class NotConfigured : BambuddyApiException("Printer server isn't configured.")
    class InvalidResponse : BambuddyApiException("Received an unexpected response from the server.")
    data class Http(val statusCode: Int, val body: String) : BambuddyApiException(
        if (body.isEmpty()) "Server returned $statusCode" else "Server returned $statusCode: $body",
    )

    class Decoding(cause: Throwable) : BambuddyApiException(
        "Couldn't parse the server response (${cause.message ?: "unknown"}).",
        cause,
    )
}

class UnassignNeedsSpoolException : Exception("That slot has no known spool to unassign.")

/**
 * Bambuddy refused to start a staged job over its filament (HTTP 409 from `/queue/{id}/start`).
 */
data class QueueStartFilamentHoldException(
    val kind: Kind,
    val problems: List<String>,
) : Exception(
    when (kind) {
        Kind.NOT_LOADED -> "The filament this job needs isn't loaded."
        Kind.TOO_SHORT -> "A spool doesn't have enough filament left for this job."
    },
) {
    enum class Kind {
        NOT_LOADED,
        TOO_SHORT,
    }

    companion object {
        fun parse(body: String): QueueStartFilamentHoldException? {
            val root = runCatching {
                NozzleCastJson.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return null
            val detail = root["detail"] as? JsonObject ?: return null
            val code = detail["code"]?.jsonPrimitive?.contentOrNull ?: return null

            return when (code) {
                "unmatched_filament" -> {
                    val missing = (detail["missing"] as? JsonArray).orEmpty()
                        .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                    QueueStartFilamentHoldException(kind = Kind.NOT_LOADED, problems = missing)
                }

                "insufficient_filament" -> {
                    val deficits = (detail["deficit"] as? JsonArray).orEmpty()
                        .mapNotNull { it as? JsonObject }
                        .map(::describeDeficit)
                    QueueStartFilamentHoldException(kind = Kind.TOO_SHORT, problems = deficits)
                }

                else -> null
            }
        }

        private fun describeDeficit(slot: JsonObject): String {
            val type = (slot["filament_type"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
                ?: "Filament"
            val needed = (slot["required_grams"] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: 0
            val left = (slot["remaining_grams"] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: 0
            return "$type: needs $needed g, $left g left"
        }
    }
}
