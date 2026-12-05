package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.PrinterCardLayout
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.InMemoryCredentialStore
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import com.victormanuel.nozzlecast.core.store.AppStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CameraSnapshotTests {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun `PrinterCardLayout fromStorage resolves all 4 layouts and defaults unknown or null to HERO`() {
        assertEquals(PrinterCardLayout.HERO, PrinterCardLayout.DEFAULT)
        assertEquals(PrinterCardLayout.CLASSIC, PrinterCardLayout.fromStorage("classic"))
        assertEquals(PrinterCardLayout.TWIN_TILES, PrinterCardLayout.fromStorage("twinTiles"))
        assertEquals(PrinterCardLayout.HERO, PrinterCardLayout.fromStorage("hero"))
        assertEquals(PrinterCardLayout.PICTURE_IN_PICTURE, PrinterCardLayout.fromStorage("pictureInPicture"))
        assertEquals(PrinterCardLayout.HERO, PrinterCardLayout.fromStorage(null))
        assertEquals(PrinterCardLayout.HERO, PrinterCardLayout.fromStorage("unknownLayout"))
    }

    @Test
    fun `cameraSnapshotBytes caches token across calls retries on 401 and 403 and clears on disconnect`() = runTest {
        var tokenMintCount = 0
        var nextStatusOverride: HttpStatusCode? = null
        val snapshotBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

        val mockHttp = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond(
                        """{"username":"vic","permissions":["printers:read"]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/printers/" -> respond(
                        """[{"id":1,"name":"Workshop X1C","model":"X1 Carbon"}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/spoolman/status" -> respond(
                        """{"enabled":false,"connected":false}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/obico/printer-status" -> respond(
                        """{"enabled":false,"per_printer":{}}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/spools",
                    "/api/v1/inventory/assignments",
                    "/api/v1/inventory/locations" -> respond("[]", HttpStatusCode.OK, jsonHeaders)

                    "/api/v1/inventory/colors/map" -> respond("""{"colors":{}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/settings/" -> respond("""{"low_stock_threshold":20}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/status" -> respond(
                        """{"id":1,"name":"Workshop X1C","connected":true,"state":"RUNNING"}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/maintenance/printers/1" -> respond(
                        """{"total_print_hours":10,"due_count":0,"warning_count":0,"maintenance_items":[]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/smart-plugs/by-printer/1" -> respond("null", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/camera/stream-token" -> {
                        tokenMintCount++
                        respond("""{"token":"tok-$tokenMintCount"}""", HttpStatusCode.OK, jsonHeaders)
                    }

                    "/api/v1/printers/1/camera/snapshot" -> {
                        val forced = nextStatusOverride
                        if (forced != null) {
                            nextStatusOverride = null
                            respond("expired", forced)
                        } else {
                            respond(snapshotBytes, HttpStatusCode.OK)
                        }
                    }

                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )

        val creds = InMemoryCredentialStore()
        val store = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
            bambuddyClientFactory = { baseUrl, apiKey, backend ->
                BambuddyApiClient(baseUrl, apiKey, backend, mockHttp)
            },
        )
        store.initialize()
        store.testAndSaveBambuddy("https://bambuddy.local", "key1")

        val snap1 = store.cameraSnapshotBytes("bb-1")
        val snap2 = store.cameraSnapshotBytes("bb-1")
        assertNotNull(snap1)
        assertNotNull(snap2)
        assertContentEquals(snapshotBytes, snap1)
        assertContentEquals(snapshotBytes, snap2)
        assertEquals(1, tokenMintCount)

        // HTTP 401 should force-mint tok-2 and succeed on retry
        nextStatusOverride = HttpStatusCode.Unauthorized
        val snap401 = store.cameraSnapshotBytes("bb-1")
        assertNotNull(snap401)
        assertEquals(2, tokenMintCount)

        // HTTP 403 should force-mint tok-3 and succeed on retry
        nextStatusOverride = HttpStatusCode.Forbidden
        val snap403 = store.cameraSnapshotBytes("bb-1")
        assertNotNull(snap403)
        assertEquals(3, tokenMintCount)

        // Disconnect clears cached token; reconnecting mints a new token (tok-4)
        store.disconnectBambuddy()
        store.testAndSaveBambuddy("https://bambuddy.local", "key2")
        val snapAfterReconnect = store.cameraSnapshotBytes("bb-1")
        assertNotNull(snapAfterReconnect)
        assertEquals(4, tokenMintCount)
    }

    @Test
    fun `liveStreamUrl supports custom fps cached token reuse and forceFreshToken`() = runTest {
        var tokenMintCount = 0
        val mockHttp = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond(
                        """{"username":"vic","permissions":["printers:read"]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/printers/" -> respond(
                        """[{"id":1,"name":"Printer A","model":"P1S"},{"id":2,"name":"Printer B","model":"H2C"}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/spoolman/status" -> respond("""{"enabled":false,"connected":false}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/obico/printer-status" -> respond("""{"enabled":false,"per_printer":{}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/inventory/spools",
                    "/api/v1/inventory/assignments",
                    "/api/v1/inventory/locations" -> respond("[]", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/inventory/colors/map" -> respond("""{"colors":{}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/settings/" -> respond("""{"low_stock_threshold":20}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/status" -> respond("""{"id":1,"name":"Printer A","connected":true,"state":"RUNNING"}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/2/status" -> respond("""{"id":2,"name":"Printer B","connected":true,"state":"RUNNING"}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/maintenance/printers/1",
                    "/api/v1/maintenance/printers/2" -> respond("""{"total_print_hours":10,"due_count":0,"warning_count":0,"maintenance_items":[]}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/smart-plugs/by-printer/1",
                    "/api/v1/smart-plugs/by-printer/2" -> respond("null", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/camera/stream-token" -> {
                        tokenMintCount++
                        respond("""{"token":"stream-tok-$tokenMintCount"}""", HttpStatusCode.OK, jsonHeaders)
                    }

                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )

        val creds = InMemoryCredentialStore()
        val store = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
            bambuddyClientFactory = { baseUrl, apiKey, backend ->
                BambuddyApiClient(baseUrl, apiKey, backend, mockHttp)
            },
        )
        store.initialize()
        store.testAndSaveBambuddy("https://bambuddy.local", "key1")

        val url1 = store.liveStreamUrl("bb-1", fps = 10, forceFreshToken = false)
        val url2 = store.liveStreamUrl("bb-2", fps = 10, forceFreshToken = false)
        assertNotNull(url1)
        assertNotNull(url2)
        assertTrue(url1.contains("/api/v1/printers/1/camera/stream?"))
        assertTrue(url1.contains("fps=10"))
        assertTrue(url1.contains("token=stream-tok-1"))
        assertTrue(url2.contains("/api/v1/printers/2/camera/stream?"))
        assertTrue(url2.contains("fps=10"))
        assertTrue(url2.contains("token=stream-tok-1"))
        assertEquals(1, tokenMintCount)

        val forced = store.liveStreamUrl("bb-1", fps = 15, forceFreshToken = true)
        assertNotNull(forced)
        assertTrue(forced.contains("fps=15"))
        assertTrue(forced.contains("token=stream-tok-2"))
        assertEquals(2, tokenMintCount)
    }
}
