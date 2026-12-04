package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyEventStream
import com.victormanuel.nozzlecast.core.network.BambuddyWebSocket
import com.victormanuel.nozzlecast.core.network.BambuddyWsEvent
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.network.RelayCoverClient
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import java.io.EOFException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class ChannelWebSocket(
    private val incoming: Channel<String>,
) : BambuddyWebSocket {
    override suspend fun receiveText(): String {
        val result = incoming.receiveCatching()
        return result.getOrNull() ?: throw EOFException("Socket closed")
    }

    override suspend fun sendText(text: String) = Unit

    override fun close() {
        incoming.close()
    }
}

class AppStoreLiveStreamTests {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun `foreground live stream applies printer_status pushes preserves REST metadata and stops on background`() = runBlocking {
        val creds = InMemoryCredentialStore()
        var currentCover = byteArrayOf(1, 2, 3)
        val initialCoverFetched = CompletableDeferred<Unit>()
        val nextCoverFetched = CompletableDeferred<Unit>()

        val http = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond(
                        """{"username":"vic","permissions":["printers:read"]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/auth/ws-token" -> respond(
                        """{"token":"live-tok"}""",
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
                        """[{"id":10,"material":"PLA","color_name":"Forest Green","rgba":"2F6B3AFF","brand":"Bambu Lab","label_weight":1000,"weight_used":100}]""",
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
                        """{"total_print_hours":125.0,"due_count":1,"warning_count":0,"maintenance_items":[{"id":7,"maintenance_type_name":"Lubricate rods","enabled":true,"interval_hours":100.0,"interval_type":"hours","hours_since_maintenance":105.0,"hours_until_due":-5.0,"is_due":true,"is_warning":false}]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/smart-plugs/by-printer/1" -> respond("null", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/cover" -> {
                        if (currentCover.contentEquals(byteArrayOf(1, 2, 3))) {
                            initialCoverFetched.complete(Unit)
                        } else {
                            nextCoverFetched.complete(Unit)
                        }
                        respond(currentCover, HttpStatusCode.OK)
                    }

                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )

        val wsChannel = Channel<String>(Channel.UNLIMITED)
        val socketConnected = CompletableDeferred<Unit>()
        val statusUpdated = CompletableDeferred<Unit>()
        val coverCleared = CompletableDeferred<Unit>()

        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = AppStore(
                bambuddyConfigStore = BambuddyConfigStore(creds),
                relayConfigStore = RelayConfigStore(creds),
                bambuddyClientFactory = { url, key, backend ->
                    BambuddyApiClient(baseUrl = url, apiKey = key, inventory = backend, httpClient = http)
                },
                relayCoverClient = RelayCoverClient(httpClient = http),
                relayAlertClient = RelayAlertClient(httpClient = http),
                eventStreamFactory = { baseUrl, fetchToken, onEvent ->
                    BambuddyEventStream(
                        baseUrl = baseUrl,
                        fetchToken = fetchToken,
                        connectSocket = {
                            socketConnected.complete(Unit)
                            ChannelWebSocket(wsChannel)
                        },
                        onEvent = { ev ->
                            onEvent(ev)
                            if (ev is BambuddyWsEvent.PrinterStatus) {
                                if (ev.status.state == "RUNNING" && ev.status.subtaskName == "NewPart.3mf") {
                                    statusUpdated.complete(Unit)
                                } else if (ev.status.state == "FINISH") {
                                    coverCleared.complete(Unit)
                                }
                            }
                        },
                    )
                },
            )

            assertTrue(store.testAndSaveBambuddy("http://bambuddy.local:8000", "secret").isSuccess)
            withTimeout(5_000) { initialCoverFetched.await() }
            assertContentEquals(byteArrayOf(1, 2, 3), store.state.value.coverImages["bb-1"])

            store.onForeground(storeScope)
            withTimeout(5_000) { socketConnected.await() }

            currentCover = byteArrayOf(9, 8, 7)
            wsChannel.send(
                """{"type":"printer_status","printer_id":1,"data":{"connected":true,"state":"RUNNING","subtask_name":"NewPart.3mf","progress":78,"remaining_time":12,"layer_num":88,"total_layers":120,"temperatures":{"nozzle":222,"nozzle_target":220,"bed":61,"bed_target":60,"chamber":39},"ams":[{"id":0,"tray":[{"id":0,"exists":true,"tray_type":"PLA","tray_color":"2F6B3AFF"}]}]}}""",
            )
            withTimeout(5_000) { statusUpdated.await() }
            withTimeout(5_000) { nextCoverFetched.await() }

            val updated = store.state.value.printers.single()
            assertEquals(BambuddyEventStream.State.Connected, store.state.value.liveStreamState)
            assertEquals(PrinterState.PRINTING, updated.state)
            assertEquals("NewPart.3mf", updated.jobFileName)
            assertEquals(0.78, updated.progress)
            assertEquals(88, updated.currentLayer)
            assertEquals(222, updated.nozzle.current)
            assertEquals(39, updated.chamber?.current)
            // REST-only fields preserved across WebSocket status updates
            assertEquals("X1 Carbon", updated.model)
            assertEquals(125.0, updated.totalPrintHours)
            assertEquals("Lubricate rods", updated.maintenanceTasks.single().name)
            assertTrue(updated.aiDetectionEnabled)
            assertEquals("bb-10", updated.amsUnits.single().trays.single().spoolId)
            assertContentEquals(byteArrayOf(9, 8, 7), store.state.value.coverImages["bb-1"])

            // Finishing the print clears active job cover from state
            wsChannel.send("""{"type":"printer_status","printer_id":1,"data":{"connected":true,"state":"FINISH"}}""")
            withTimeout(5_000) { coverCleared.await() }
            val finished = store.state.value.printers.single()
            assertEquals(PrinterState.FINISHED, finished.state)
            assertNull(finished.jobFileName)
            assertNull(store.state.value.coverImages["bb-1"])

            // Going to background shuts down the WebSocket cleanly
            store.onBackground()
            assertEquals(BambuddyEventStream.State.Idle, store.state.value.liveStreamState)
        } finally {
            wsChannel.close()
            storeScope.cancel()
        }
    }
}
