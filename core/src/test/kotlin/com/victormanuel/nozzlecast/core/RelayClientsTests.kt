package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.network.RelayCoverClient
import com.victormanuel.nozzlecast.core.storage.RelayConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayClientsTests {
    private val config = RelayConfig(url = "https://relay.example.com", authSecret = "relay-secret")

    @Test
    fun `RelayCoverClient normalizes printer id and handles displayCover statuses`() = runTest {
        val sampleBytes = byteArrayOf(1, 2, 3, 4)
        val client = RelayCoverClient(
            HttpClient(
                MockEngine { request ->
                    assertEquals("Bearer relay-secret", request.headers[HttpHeaders.Authorization])
                    when (request.url.encodedPath) {
                        "/cover/vich2c" -> {
                            assertEquals("auto", request.url.parameters["bg"])
                            assertEquals("256", request.url.parameters["width"])
                            assertEquals("256", request.url.parameters["height"])
                            respond(sampleBytes, HttpStatusCode.OK)
                        }

                        "/cover/oldrelay" -> respond("bad option", HttpStatusCode.BadRequest)
                        "/cover/archive/42" -> respond(sampleBytes, HttpStatusCode.OK)
                        else -> respond("not found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )

        val result = client.displayCoverImageData(config, "Vic H2C", widthPx = 256, heightPx = 256)
        assertTrue(result is RelayCoverClient.DisplayCover.Image)
        assertContentEquals(sampleBytes, result.bytes)

        assertEquals(
            RelayCoverClient.DisplayCover.Unsupported,
            client.displayCoverImageData(config, "old-relay", widthPx = 128, heightPx = 128),
        )
        assertEquals(
            RelayCoverClient.DisplayCover.Unavailable,
            client.displayCoverImageData(config, "missing", widthPx = 128, heightPx = 128),
        )
        assertContentEquals(sampleBytes, client.archiveCoverData(config, 42))
    }

    @Test
    fun `RelayAlertClient handles delivery, feed, photo, and mute sync`() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val photoBytes = byteArrayOf(9, 8, 7)
        val client = RelayAlertClient(
            HttpClient(
                MockEngine { request ->
                    assertEquals("Bearer relay-secret", request.headers[HttpHeaders.Authorization])
                    when (request.url.encodedPath) {
                        "/alerts/status" -> respond("""{"active":true,"pushes":false}""", HttpStatusCode.OK, jsonHeaders)
                        "/alerts" -> {
                            assertEquals("dev-1", request.url.parameters["device"])
                            assertEquals("10", request.url.parameters["after"])
                            respond(
                                """{"items":[{"id":11,"receivedAt":"2026-10-01T12:00:00Z","title":"Done","body":"Print complete","photoID":"p1"}],"latestId":11}""",
                                HttpStatusCode.OK,
                                jsonHeaders,
                            )
                        }

                        "/alert-photo/p1" -> respond(photoBytes, HttpStatusCode.OK)
                        "/muted-alerts" -> {
                            assertEquals(HttpMethod.Put, request.method)
                            val bodyText = (request.body as TextContent).text
                            val json = NozzleCastJson.parseToJsonElement(bodyText).jsonObject
                            assertEquals("dev-1", json["token"]?.jsonPrimitive?.content)
                            assertEquals(1, json["alerts"]?.jsonArray?.size)
                            respond("{}", HttpStatusCode.OK, jsonHeaders)
                        }

                        else -> respond("Not Found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )

        val delivery = client.delivery(config)
        assertEquals(RelayAlertClient.Delivery(active = true, pushes = false), delivery)

        val feed = client.fetchAlerts(config, deviceKey = "dev-1", after = 10)
        assertEquals(11, feed.latestId)
        assertEquals(1, feed.items.size)
        assertEquals("p1", feed.items[0].photoID)

        assertContentEquals(photoBytes, client.photo(config, "p1"))
        assertTrue(
            client.syncMutes(
                config,
                deviceKey = "dev-1",
                mutedAlerts = listOf(RelayAlertClient.MutedAlert("Title", "Body")),
            ),
        )

        // Malformed 200 on /alerts/status returns null (not inactive)
        val badStatusClient = RelayAlertClient(
            HttpClient(MockEngine { respond("<html>login</html>", HttpStatusCode.OK) }),
        )
        assertNull(badStatusClient.delivery(config))

        // 404 on older relay reports inactive
        val oldRelayClient = RelayAlertClient(
            HttpClient(MockEngine { respond("Not Found", HttpStatusCode.NotFound) }),
        )
        assertEquals(RelayAlertClient.Delivery(active = false, pushes = true), oldRelayClient.delivery(config))
        assertFalse(oldRelayClient.syncMutes(null, "dev-1", emptyList()))
    }
}
