package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyApiException
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ErrorHandlingAndBackendTests {
    @Test
    fun `4xx and decoding errors count as server answers`() {
        assertTrue(BambuddyApiClient.serverAnswered(BambuddyApiException.Http(400, "not enabled")))
        assertTrue(BambuddyApiClient.serverAnswered(BambuddyApiException.Http(404, "")))
        assertTrue(BambuddyApiClient.serverAnswered(BambuddyApiException.Decoding(IllegalStateException("bad"))))
    }

    @Test
    fun `5xx and network outages are not server answers`() {
        assertFalse(BambuddyApiClient.serverAnswered(BambuddyApiException.Http(502, "Bad Gateway")))
        assertFalse(BambuddyApiClient.serverAnswered(BambuddyApiException.Http(503, "")))
        assertFalse(BambuddyApiClient.serverAnswered(SocketTimeoutException("timeout")))
        assertFalse(BambuddyApiClient.serverAnswered(CancellationException("cancelled")))
    }

    @Test
    fun `inventoryBackend detects spoolman and built-in and falls back on 401`() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

        val spoolmanClient = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "secret",
            httpClient = HttpClient(
                MockEngine {
                    respond("""{"enabled":true,"connected":true}""", HttpStatusCode.OK, jsonHeaders)
                },
            ),
        )
        assertEquals(InventoryBackend.SPOOLMAN, spoolmanClient.inventoryBackend())

        val fallbackSpoolmanClient = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "secret",
            httpClient = HttpClient(
                MockEngine { req ->
                    when (req.url.encodedPath) {
                        "/api/v1/spoolman/status" -> respond("Forbidden", HttpStatusCode.Forbidden)
                        "/api/v1/spoolman/inventory/spools" -> respond("[]", HttpStatusCode.OK, jsonHeaders)
                        else -> respond("Not Found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        assertEquals(InventoryBackend.SPOOLMAN, fallbackSpoolmanClient.inventoryBackend())

        val builtInFallbackClient = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "secret",
            httpClient = HttpClient(
                MockEngine { req ->
                    when (req.url.encodedPath) {
                        "/api/v1/spoolman/status" -> respond("Unauthorized", HttpStatusCode.Unauthorized)
                        "/api/v1/spoolman/inventory/spools" -> respond("not enabled", HttpStatusCode.BadRequest)
                        else -> respond("Not Found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        assertEquals(InventoryBackend.BUILT_IN, builtInFallbackClient.inventoryBackend())

        val outageClient = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "secret",
            httpClient = HttpClient(
                MockEngine {
                    respond("Bad Gateway", HttpStatusCode.BadGateway)
                },
            ),
        )
        assertNull(outageClient.inventoryBackend())
    }

    @Test
    fun `HTTP 421 retries once with fresh client`() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        var freshCalls = 0
        val primary = HttpClient(
            MockEngine {
                respond("Misdirected Request", HttpStatusCode.fromValue(421))
            },
        )
        val client = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "my-key",
            httpClient = primary,
            freshHttpClientFactory = {
                freshCalls++
                HttpClient(
                    MockEngine { req ->
                        assertEquals("Bearer my-key", req.headers[HttpHeaders.Authorization])
                        respond("""{"username":"vic","permissions":["printers:read"]}""", HttpStatusCode.OK, jsonHeaders)
                    },
                )
            },
        )

        val me = client.me()
        assertEquals(1, freshCalls)
        assertEquals("vic", me.username)
        assertEquals(listOf("printers:read"), me.permissions)
    }

    @Test
    fun `smartPlug handles bare null response`() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val client = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "my-key",
            httpClient = HttpClient(
                MockEngine {
                    respond("null", HttpStatusCode.OK, jsonHeaders)
                },
            ),
        )
        assertNull(client.smartPlug(1))
    }
}
