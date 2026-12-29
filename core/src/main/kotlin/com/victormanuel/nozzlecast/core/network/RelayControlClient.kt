package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.model.PrinterIdNormalizer
import com.victormanuel.nozzlecast.core.storage.RelayConfig
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.network.sockets.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Kotlin port of the iOS app's RelayControlClient.swift (iOS PR 218).

enum class RelayControlAction(val wire: String) {
    PAUSE("pause"), RESUME("resume"), STOP("stop");

    companion object {
        fun fromWire(value: String): RelayControlAction? = entries.firstOrNull { it.wire == value.trim().lowercase() }
    }
}

@Serializable
data class RelayControlledPrinter(
    val id: String,
    val name: String = "",
    val serial: String? = null,
)

/** What the relay's optional control bridge (`GET /control/status`) offers. */
data class RelayControlStatus(
    val enabled: Boolean = false,
    val reachable: Boolean = false,
    val actions: Set<RelayControlAction> = emptySet(),
    val printers: List<RelayControlledPrinter> = emptyList(),
) {
    /** The actions the relay can run on the printer called [name], or none when it doesn't control it. */
    fun actionsFor(name: String, serial: String? = null): Set<RelayControlAction> {
        if (!enabled || !reachable) return emptySet()
        val wanted = PrinterIdNormalizer.normalizedId(name)
        val wantedSerial = serial?.trim()?.takeIf { it.isNotEmpty() }?.let { PrinterIdNormalizer.normalizedId(it) }
        val matches = printers.any { entry ->
            PrinterIdNormalizer.normalizedId(entry.id) == wanted ||
                PrinterIdNormalizer.normalizedId(entry.name) == wanted ||
                (wantedSerial != null && entry.serial?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { PrinterIdNormalizer.normalizedId(it) } == wantedSerial)
        }
        return if (matches) actions else emptySet()
    }

    companion object {
        val DISABLED = RelayControlStatus()
    }
}

class RelayControlException(message: String) : Exception(message)

@Serializable
private data class RelayControlStatusDto(
    val enabled: Boolean = false,
    val reachable: Boolean = false,
    val actions: List<String>? = null,
    val printers: List<RelayControlledPrinter>? = null,
)

@Serializable
private data class RelayControlErrorDto(@SerialName("error") val error: String = "")

/**
 * Routes print-job controls (pause, resume, stop) through the user's `nozzlecast-relay`
 * (`GET /control/status`, `POST /control/:printerID/:action`) when the relay has an optional control bridge
 * configured. This keeps Bambu Lab printers in Cloud Mode without requiring Developer LAN mode.
 */
class RelayControlClient(
    private val httpClient: HttpClient = RelayCoverClient.defaultHttpClient(),
    /** How long a command may wait for the relay's answer. The bridge waits for the printer, so keep this generous. */
    private val sendTimeoutMs: Long = SEND_TIMEOUT_MS,
) {
    /**
     * Asks the relay what its control bridge offers. Returns [RelayControlStatus.DISABLED] when no relay is
     * configured or the relay predates `/control/status` (404), and null when it couldn't be asked or
     * answered something unreadable.
     */
    suspend fun status(config: RelayConfig?): RelayControlStatus? {
        if (config == null) return RelayControlStatus.DISABLED
        return try {
            val response = httpClient.get(url(config, "control", "status")) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
                timeout { requestTimeoutMillis = 15_000 }
            }
            when (response.status.value) {
                200 -> {
                    val dto = NozzleCastJson.decodeFromString<RelayControlStatusDto>(response.bodyAsText())
                    RelayControlStatus(
                        enabled = dto.enabled,
                        reachable = dto.reachable,
                        actions = dto.actions.orEmpty().mapNotNull { RelayControlAction.fromWire(it) }.toSet(),
                        printers = dto.printers.orEmpty(),
                    )
                }
                404 -> RelayControlStatus.DISABLED
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** Sends [action] for the printer called [printerName]. Throws [RelayControlException] with the relay's reason. */
    suspend fun send(config: RelayConfig?, action: RelayControlAction, printerName: String) {
        if (config == null) throw RelayControlException("Relay is not configured.")
        val response = try {
            httpClient.post(url(config, "control", PrinterIdNormalizer.normalizedId(printerName), action.wire)) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
                // The control bridge waits for the printer to act, which can take most of a minute.
                timeout { requestTimeoutMillis = sendTimeoutMs; socketTimeoutMillis = sendTimeoutMs }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw RelayControlException(TIMED_OUT_MESSAGE)
        } catch (e: SocketTimeoutException) {
            throw RelayControlException(TIMED_OUT_MESSAGE)
        } catch (e: Throwable) {
            throw RelayControlException(e.message ?: "Couldn't reach the relay.")
        }
        val code = response.status.value
        if (code in 200..299) return
        val reason = runCatching { NozzleCastJson.decodeFromString<RelayControlErrorDto>(response.bodyAsText()).error }.getOrNull()
        throw RelayControlException(reason?.takeIf { it.isNotBlank() } ?: "Relay answered HTTP $code")
    }

    companion object {
        const val SEND_TIMEOUT_MS = 55_000L

        /** A command that timed out may still have been applied, so this never says "failed" and the app never retries it. */
        const val TIMED_OUT_MESSAGE =
            "The relay didn't answer in time. The printer may still have received the command, so check its state before trying again."
    }

    private fun url(config: RelayConfig, vararg segments: String): String =
        URLBuilder(config.url.trimEnd('/')).apply { appendPathSegments(segments.toList()) }.buildString()
}
