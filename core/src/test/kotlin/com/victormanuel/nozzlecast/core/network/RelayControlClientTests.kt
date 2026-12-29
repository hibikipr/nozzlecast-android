package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.storage.RelayConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayControlClientTests {
    private val config = RelayConfig("https://relay.example.com/", "secret")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun client(handler: (io.ktor.client.request.HttpRequestData) -> Pair<HttpStatusCode, String>) =
        RelayControlClient(
            HttpClient(MockEngine { request ->
                val (status, body) = handler(request)
                respond(body, status, json)
            }) { install(HttpTimeout) },
        )

    @Test
    fun statusParsesActionsAndMatchesPrintersByNameOrId() = runTest {
        val c = client { _ ->
            HttpStatusCode.OK to """{"enabled":true,"reachable":true,"actions":["pause","RESUME","stop","nope"],
                "printers":[{"id":"studioh2c","name":"Studio H2C"},{"id":"x","name":"Other","serial":"01P-99"}]}"""
        }
        val status = assertNotNullStatus(c.status(config))
        assertEquals(setOf(RelayControlAction.PAUSE, RelayControlAction.RESUME, RelayControlAction.STOP), status.actionsFor("Studio H2C"))
        assertEquals(status.actions, status.actionsFor("studio-h2c"))
        assertEquals(status.actions, status.actionsFor("Renamed", serial = "01p 99"))
        assertTrue(status.actionsFor("Loft P3C").isEmpty())
    }

    @Test
    fun disabledOrUnreachableBridgeAdvertisesNothing() {
        val down = RelayControlStatus(enabled = true, reachable = false, actions = setOf(RelayControlAction.STOP), printers = listOf(RelayControlledPrinter("a", "A")))
        assertTrue(down.actionsFor("A").isEmpty())
        assertTrue(RelayControlStatus.DISABLED.actionsFor("A").isEmpty())
    }

    @Test
    fun oldRelayIs404DisabledAndOtherFailuresAreUnknown() = runTest {
        assertEquals(RelayControlStatus.DISABLED, client { HttpStatusCode.NotFound to "" }.status(config))
        assertNull(client { HttpStatusCode.InternalServerError to "" }.status(config))
        assertEquals(RelayControlStatus.DISABLED, client { HttpStatusCode.OK to "" }.status(null))
    }

    @Test
    fun sendPostsToTheNormalisedPrinterAndAction() = runTest {
        var seen: Pair<HttpMethod, String>? = null
        var auth: String? = null
        client { r ->
            seen = r.method to r.url.encodedPath
            auth = r.headers[HttpHeaders.Authorization]
            HttpStatusCode.OK to "{}"
        }.send(config, RelayControlAction.PAUSE, "Studio H2C")
        assertEquals(HttpMethod.Post to "/control/studioh2c/pause", seen)
        assertEquals("Bearer secret", auth)
    }

    @Test
    fun sendSurfacesTheRelaysReason() = runTest {
        val e = assertFailsWith<RelayControlException> {
            client { HttpStatusCode.BadGateway to """{"error":"Printer didn't answer"}""" }.send(config, RelayControlAction.STOP, "A")
        }
        assertEquals("Printer didn't answer", e.message)
        val e2 = assertFailsWith<RelayControlException> { client { HttpStatusCode.Forbidden to "x" }.send(config, RelayControlAction.STOP, "A") }
        assertEquals("Relay answered HTTP 403", e2.message)
        assertFailsWith<RelayControlException> { client { HttpStatusCode.OK to "" }.send(null, RelayControlAction.STOP, "A") }
    }

    @Test
    fun aTimedOutCommandIsReportedAsPossiblyApplied() = runTest {
        val slow = RelayControlClient(
            HttpClient(MockEngine { _ -> throw HttpRequestTimeoutException("http://x", 1) }) { install(HttpTimeout) },
        )
        val e = assertFailsWith<RelayControlException> { slow.send(config, RelayControlAction.STOP, "A") }
        assertEquals(RelayControlClient.TIMED_OUT_MESSAGE, e.message)
        assertTrue(!e.message.orEmpty().contains("failed", ignoreCase = true))
    }

    private fun assertNotNullStatus(s: RelayControlStatus?): RelayControlStatus = s ?: error("status was null")
}
