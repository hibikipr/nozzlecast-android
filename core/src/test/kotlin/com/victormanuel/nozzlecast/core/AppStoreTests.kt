package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.network.RelayCoverClient
import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.InMemoryCredentialStore
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.core.store.ConnectionStatus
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AppStoreTests {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun makeMockBambuddyHttp(coverBytes: ByteArray = byteArrayOf(5, 6, 7)): HttpClient =
        HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond(
                        """{"username":"vic","permissions":["printers:read","inventory:read"]}""",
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
                        """{"enabled":true,"per_printer":{"1":{}}}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/spools" -> respond(
                        """[{"id":10,"material":"PLA","color_name":"Forest Green","rgba":"2F6B3AFF","brand":"Bambu Lab","label_weight":1000,"weight_used":250}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/assignments" -> respond(
                        """[{"id":1,"spool_id":10,"printer_id":1,"ams_id":0,"tray_id":0}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/locations" -> respond("[]", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/inventory/colors/map" -> respond("""{"colors":{}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/settings/" -> respond("""{"low_stock_threshold":20}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/status" -> respond(
                        """{"id":1,"name":"Workshop X1C","connected":true,"state":"RUNNING","subtask_name":"Benchy.3mf","progress":50,"remaining_time":45,"temperatures":{"nozzle":220,"nozzle_target":220,"bed":60,"bed_target":60},"ams":[{"id":0,"tray":[{"id":0,"exists":true,"tray_type":"PLA","tray_color":"2F6B3AFF"}]}]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/maintenance/printers/1" -> respond(
                        """{"total_print_hours":10,"due_count":0,"warning_count":0,"maintenance_items":[]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/smart-plugs/by-printer/1" -> respond("null", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/cover" -> respond(coverBytes, HttpStatusCode.OK)
                    "/api/v1/printers/camera/stream-token" -> respond("""{"token":"tok123"}""", HttpStatusCode.OK, jsonHeaders)
                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )

    @Test
    fun `zero-config initialize loads demo printers and spools`() = runTest {
        val creds = InMemoryCredentialStore()
        val store = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
        )

        store.initialize()
        val state = store.state.value
        assertTrue(state.isShowingDemoData)
        assertEquals(ConnectionStatus.NotConfigured, state.connectionStatus)
        assertEquals(6, state.printers.size)
        assertTrue(state.spools.isNotEmpty())
    }

    @Test
    fun `testAndSaveBambuddy connects, refreshes printers, fetches covers, and disconnects cleanly`() = runTest {
        val creds = InMemoryCredentialStore()
        val relayCoverBytes = byteArrayOf(1, 2, 3, 4)
        val bambuddyCoverBytes = byteArrayOf(5, 6, 7, 8)
        val relayHttp = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/alerts/status" -> respond("""{"active":true,"pushes":false}""", HttpStatusCode.OK, jsonHeaders)
                    "/cover/workshopx1c" -> respond(relayCoverBytes, HttpStatusCode.OK)
                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )
        val bambuddyHttp = makeMockBambuddyHttp(coverBytes = bambuddyCoverBytes)

        val store = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
            bambuddyClientFactory = { baseUrl, apiKey, backend ->
                BambuddyApiClient(baseUrl, apiKey, backend, bambuddyHttp)
            },
            relayCoverClient = RelayCoverClient(relayHttp),
            relayAlertClient = RelayAlertClient(relayHttp),
        )
        store.initialize()

        val result = store.testAndSaveBambuddy("bambuddy.local:8000", "bb_key")
        assertTrue(result.isSuccess)
        assertEquals("vic", result.getOrNull())

        var state = store.state.value
        assertFalse(state.isShowingDemoData)
        assertEquals(ConnectionStatus.Connected("vic", setOf("printers:read", "inventory:read")), state.connectionStatus)
        assertEquals(1, state.printers.size)
        assertEquals(PrinterState.PRINTING, state.printers[0].state)
        assertEquals("Benchy.3mf", state.printers[0].jobFileName)
        // Without relay, cover falls back to Bambuddy
        assertContentEquals(bambuddyCoverBytes, state.coverImages["bb-1"])

        // Adding relay switches cover source to relay
        val relayRes = store.saveRelay("https://relay.example.com", "secret")
        assertTrue(relayRes.isSuccess)
        state = store.state.value
        assertTrue(state.relayConfigured)
        assertEquals(RelayAlertClient.Delivery(active = true, pushes = false), state.relayAlertsDelivery)

        val streamUrl = store.liveStreamUrl("bb-1")
        assertNotNull(streamUrl)
        assertTrue(streamUrl.contains("token=tok123"))

        store.disconnectBambuddy()
        assertTrue(store.state.value.isShowingDemoData)
        assertEquals(ConnectionStatus.NotConfigured, store.state.value.connectionStatus)
    }

    @Test
    fun `onForeground recovers when Keystore was unavailable at boot`() = runTest {
        val creds = InMemoryCredentialStore(
            mapOf(
                BambuddyConfigStore.KEY_SERVER_URL to "https://bambuddy.local",
                BambuddyConfigStore.KEY_API_KEY to "bb_key",
            ),
        )
        creds.simulatedReadUnavailable = IllegalStateException("Device locked")

        val bambuddyHttp = makeMockBambuddyHttp()
        val store = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
            bambuddyClientFactory = { baseUrl, apiKey, backend ->
                BambuddyApiClient(baseUrl, apiKey, backend, bambuddyHttp)
            },
        )

        store.initialize()
        // Must NOT overwrite with demo data while storage is unavailable
        assertTrue(store.bambuddyConfigStore.state.value.storageWasUnavailable)
        assertTrue(store.state.value.printers.isEmpty())

        creds.simulatedReadUnavailable = null
        store.onForeground()
        assertFalse(store.bambuddyConfigStore.state.value.storageWasUnavailable)
        assertEquals(1, store.state.value.printers.size)
        assertEquals("Workshop X1C", store.state.value.printers[0].name)
    }
}
