package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.PrintVerdict
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.ShoppingListItem
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.QueueStartFilamentHoldException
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
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppStorePhase2Tests {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private data class RecordedCall(
        val method: HttpMethod,
        val path: String,
        val query: String,
        val body: String,
    )

    private fun createLiveStore(
        calls: MutableList<RecordedCall>,
        spoolman: Boolean = false,
        developerMode: Boolean = true,
        holdOnFirstStart: Boolean = false,
    ): AppStore {
        var holdsRemaining = if (holdOnFirstStart) 1 else 0
        val archiveCoverBytes = byteArrayOf(7, 7, 7)

        val bambuddyHttp = HttpClient(
            MockEngine { req ->
                val body = (req.body as? TextContent)?.text.orEmpty()
                calls.add(RecordedCall(req.method, req.url.encodedPath, req.url.encodedQuery, body))
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond("""{"username":"vic","permissions":["printers:read","inventory:write"]}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/" -> respond("""[{"id":1,"name":"Office P1S","model":"P1S"}]""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/spoolman/status" -> respond("""{"enabled":$spoolman,"connected":true}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/obico/printer-status" -> respond("""{"enabled":false,"per_printer":{}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/inventory/spools",
                    "/api/v1/spoolman/inventory/spools",
                    -> respond(
                        """[{"id":10,"material":"PLA","color_name":"Green","rgba":"2F6B3AFF","brand":"Bambu Lab","label_weight":1000,"weight_used":850},{"id":11,"material":"PETG","color_name":"Blue","rgba":"2A5FCCFF","brand":"Polymaker","label_weight":1000,"weight_used":100}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/assignments" -> respond(
                        """[{"id":1,"spool_id":10,"printer_id":1,"ams_id":0,"tray_id":0}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/spoolman/inventory/slot-assignments/all" -> respond(
                        """[{"printer_id":1,"ams_id":0,"tray_id":0,"spoolman_spool_id":10}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/locations" -> respond("[]", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/inventory/colors/map" -> respond("""{"colors":{}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/settings/" -> respond("""{"low_stock_threshold":20}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/status" -> respond(
                        """{"id":1,"name":"Office P1S","connected":true,"state":"RUNNING","subtask_name":"Hook.3mf","progress":50,"remaining_time":30,"developer_mode":$developerMode,"chamber_light":false,"ams":[{"id":0,"tray":[{"id":0,"exists":true,"tray_type":"PLA","tray_color":"2F6B3AFF"},{"id":1,"exists":false}]}]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/maintenance/printers/1" -> respond(
                        """{"total_print_hours":50,"due_count":1,"warning_count":0,"maintenance_items":[{"id":7,"maintenance_type_name":"Lube rails","enabled":true,"interval_hours":50,"interval_type":"hours","hours_since_maintenance":52,"hours_until_due":-2,"is_due":true,"is_warning":false}]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/smart-plugs/by-printer/1" -> respond("""{"id":5,"name":"Printer Plug"}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/smart-plugs/5/status" -> respond("""{"state":"OFF","reachable":true,"energy":{"power":1.2}}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/1/cover" -> respond("missing", HttpStatusCode.NotFound)

                    "/api/v1/queue/" -> respond(
                        """[{"id":101,"printer_id":1,"archive_id":50,"archive_name":"Bracket.3mf","position":1,"status":"pending","manual_start":true},{"id":102,"target_model":"P1S","archive_id":51,"archive_name":"Clip.3mf","position":2,"status":"pending","manual_start":false}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/print-log/" -> respond(
                        """{"items":[{"id":201,"archive_id":50,"print_name":"Bracket.3mf","printer_id":1,"status":"completed","created_at":"2026-10-01T12:00:00Z"}],"total":1,"deleted_archive_ids":[]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/print-log/201/thumbnail" -> respond("none", HttpStatusCode.NotFound)

                    "/api/v1/queue/101/start" -> {
                        if (holdsRemaining > 0 && !req.url.encodedQuery.contains("skip_filament_check=true")) {
                            holdsRemaining--
                            respond(
                                """{"detail":{"code":"unmatched_filament","missing":["PLA #FFFFFF"]}}""",
                                HttpStatusCode.Conflict,
                                jsonHeaders,
                            )
                        } else {
                            respond("{}", HttpStatusCode.OK, jsonHeaders)
                        }
                    }

                    "/api/v1/inventory/shopping-list" -> respond(
                        """[{"id":30,"material":"PLA","brand":"Bambu Lab","color_name":"Green","quantity_spools":1,"status":"pending"}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    "/api/v1/inventory/spools/10/usage" -> respond(
                        """[{"id":1,"printer_id":1,"print_name":"Bracket.3mf","weight_used":24.0,"status":"completed","created_at":"2026-10-01T12:00:00Z"}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                    else -> respond("""{"id":12,"material":"PETG"}""", HttpStatusCode.OK, jsonHeaders)
                }
            },
        )

        val relayHttp = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/alerts/status" -> respond("""{"active":false,"pushes":false}""", HttpStatusCode.OK, jsonHeaders)
                    "/cover/archive/50" -> respond(archiveCoverBytes, HttpStatusCode.OK)
                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )

        val creds = InMemoryCredentialStore()
        return AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
            bambuddyClientFactory = { baseUrl, apiKey, backend ->
                BambuddyApiClient(baseUrl, apiKey, backend, bambuddyHttp)
            },
            relayCoverClient = RelayCoverClient(relayHttp),
        )
    }

    @Test
    fun `queue start 409 hold, Print Anyway, reorder, verdicts, and archive cover fallback`() = runTest {
        val calls = mutableListOf<RecordedCall>()
        val store = createLiveStore(calls, holdOnFirstStart = true)
        store.initialize()
        store.testAndSaveBambuddy("https://bambuddy.test", "key")
        store.saveRelay("https://relay.test", "secret")

        store.loadPrints()
        assertEquals(2, store.state.value.queue.size)
        assertTrue(store.state.value.serverRatesEachPrint)
        assertTrue(store.state.value.printHistory[0].acceptsVerdict)

        // First start returns 409 filament hold without setting actionError
        store.startQueuedPrint("q-101")
        val hold = store.state.value.filamentHold
        assertNotNull(hold)
        assertEquals(QueueStartFilamentHoldException.Kind.NOT_LOADED, hold.hold.kind)
        assertNull(store.state.value.actionError)
        assertTrue(store.state.value.queue.first { it.id == "q-101" }.isStaged)

        // Print Anyway skips filament check
        store.startQueuedPrintByBambuddyId(hold.itemId, skipFilamentCheck = true)
        assertNull(store.state.value.filamentHold)
        assertTrue(calls.any { it.path == "/api/v1/queue/101/start" && it.query.contains("skip_filament_check=true") })

        // Reorder pending items
        assertTrue(store.canMoveQueuedPrint("q-101", 1))
        store.moveQueuedPrint("q-101", 1)
        assertTrue(calls.any { it.path == "/api/v1/queue/reorder" && it.method == HttpMethod.Post })

        // Verdict sends run_id on Bambuddy 1.3.0+
        store.setVerdict("log-201", PrintVerdict.GOOD)
        val verdictCall = calls.last { it.path == "/api/v1/archives/50" }
        assertEquals(HttpMethod.Patch, verdictCall.method)
        assertTrue(verdictCall.body.contains(""""run_id":201"""))
        assertTrue(verdictCall.body.contains(""""user_verdict":"good""""))

        // Archive cover falls back to relay on 404 from Bambuddy print-log thumbnail
        store.loadArchiveCover(store.state.value.printHistory[0])
        assertContentEquals(byteArrayOf(7, 7, 7), store.state.value.archiveCovers[201])
    }

    @Test
    fun `printer controls, developer mode guard, maintenance, and smart plug`() = runTest {
        val calls = mutableListOf<RecordedCall>()
        val lockedStore = createLiveStore(calls, developerMode = false)
        lockedStore.initialize()
        lockedStore.testAndSaveBambuddy("https://bambuddy.test", "key")

        // Developer mode off blocks pause/stop/home/rereadRfid, allows chamber light + smart plug
        lockedStore.pausePrinter("bb-1")
        assertNotNull(lockedStore.state.value.actionError)
        assertFalse(calls.any { it.path == "/api/v1/printers/1/print/pause" })

        lockedStore.clearActionError()
        lockedStore.setChamberLight("bb-1", true)
        assertTrue(lockedStore.state.value.printers[0].lightOn)
        assertTrue(calls.any { it.path == "/api/v1/printers/1/chamber-light" })

        lockedStore.setSmartPlug("bb-1", true)
        assertEquals(true, lockedStore.state.value.printers[0].smartPlug?.isOn)
        assertTrue(calls.any { it.path == "/api/v1/smart-plugs/5/control" })

        lockedStore.performMaintenance("bb-1", 7)
        assertTrue(calls.any { it.path == "/api/v1/maintenance/items/7/perform" })
    }

    @Test
    fun `AMS assign and Spoolman unassign, spool CRUD, usage, and shopping list`() = runTest {
        val calls = mutableListOf<RecordedCall>()
        val store = createLiveStore(calls, spoolman = true)
        store.initialize()
        store.testAndSaveBambuddy("https://bambuddy.test", "key")
        assertEquals(InventoryBackend.SPOOLMAN, store.state.value.inventoryBackend)

        // Spoolman unassign uses spool id route
        store.unassignSlot("bb-1", amsIndex = 0, trayIndex = 0)
        assertTrue(calls.any { it.path == "/api/v1/spoolman/inventory/slot-assignments/10" && it.method == HttpMethod.Delete })

        // Assign spool 11 to slot 1
        store.assignSpool("bb-11", "bb-1", amsIndex = 0, trayIndex = 1)
        assertTrue(calls.any { it.path == "/api/v1/spoolman/inventory/slot-assignments" && it.body.contains(""""spoolman_spool_id":11""") })

        // Shopping list dedupe and status update
        store.loadShoppingList()
        assertEquals(1, store.state.value.shoppingList.size)
        // Spool 10 matches existing item -> deduped
        val beforeCalls = calls.size
        store.addToShoppingList(store.spoolById("bb-10")!!)
        assertEquals(beforeCalls, calls.size)

        store.setShoppingListStatus("shop-30", ShoppingListItem.Status.PURCHASED)
        assertTrue(calls.any { it.path == "/api/v1/inventory/shopping-list/30/status" })

        // Spoolman mode returns null for spoolUsage (built-in only)
        assertNull(store.loadSpoolUsage("bb-10"))

        // Demo mode local mutations work offline
        val demoStore = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(InMemoryCredentialStore()),
            relayConfigStore = RelayConfigStore(InMemoryCredentialStore()),
        )
        demoStore.initialize()
        val firstSpool = demoStore.state.value.spools.first()
        demoStore.archiveSpool(firstSpool.id)
        assertTrue(demoStore.state.value.archivedSpools.any { it.id == firstSpool.id })
        demoStore.restoreSpool(firstSpool.id)
        assertTrue(demoStore.state.value.spools.any { it.id == firstSpool.id })
        assertTrue(demoStore.spoolById(firstSpool.id)?.location is SpoolLocation.Storage)
    }
}
