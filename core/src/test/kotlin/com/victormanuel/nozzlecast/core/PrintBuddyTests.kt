package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.PrinterExtras
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyPrinterDto
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PrintBuddy (a Bambuddy fork) sends a per-printer `provider`; Bambuddy doesn't. */
class PrintBuddyTests {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun `printer dto reads provider and treats a missing one as null`() {
        val withProvider = NozzleCastJson.decodeFromString<BambuddyPrinterDto>(
            """{"id":2,"name":"Voron","model":"Voron 2.4","provider":"moonraker"}""",
        )
        assertEquals("moonraker", withProvider.provider)
        val without = NozzleCastJson.decodeFromString<BambuddyPrinterDto>("""{"id":1,"name":"A1","model":"A1"}""")
        assertNull(without.provider)
    }

    @Test
    fun `printer is a Bambu one unless the provider says otherwise`() {
        fun map(provider: String?) = BambuddyMapper.mapPrinter(
            dto = BambuddyPrinterDto(id = 1, name = "P", model = "M", provider = provider),
            extras = PrinterExtras(),
            obico = null,
            assignmentsByPrinterSlot = emptyMap(),
        )
        assertTrue(map(null).isBambuProvider)
        assertTrue(map("bambu").isBambuProvider)
        assertTrue(map("Bambu").isBambuProvider)
        assertFalse(map("moonraker").isBambuProvider)
        assertFalse(map("prusalink").isBambuProvider)
    }

    /** A simulated PrintBuddy with one Klipper printer running "Cube.gcode" and the given archive list. */
    private suspend fun klipperStore(coverRequests: AtomicInteger, archivesJson: String, thumbnail: ByteArray): AppStore {
        val http = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond("""{"username":"vic","permissions":["printers:read"]}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/" -> respond(
                        """[{"id":1,"name":"Voron","model":"Voron 2.4","provider":"klipper"}]""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )
                    "/api/v1/printers/1/status" -> respond(
                        """{"id":1,"name":"Voron","connected":true,"state":"RUNNING","subtask_name":"Cube.gcode","progress":50}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )
                    "/api/v1/printers/1/cover" -> {
                        coverRequests.incrementAndGet()
                        respond("Not Found", HttpStatusCode.NotFound)
                    }
                    "/api/v1/archives/" -> respond(archivesJson, HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/archives/31/thumbnail" -> respond(thumbnail, HttpStatusCode.OK)
                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
        )
        val creds = InMemoryCredentialStore()
        val store = AppStore(
            bambuddyConfigStore = BambuddyConfigStore(creds),
            relayConfigStore = RelayConfigStore(creds),
            bambuddyClientFactory = { baseUrl, apiKey, backend -> BambuddyApiClient(baseUrl, apiKey, backend, http) },
        )
        store.initialize()
        assertTrue(store.testAndSaveBambuddy("printbuddy.local:8000", "bb_key").isSuccess)
        store.refresh()
        return store
    }

    @Test
    fun `a non-Bambu printer takes its cover from the archive thumbnail and never asks for cover`() = runTest {
        val coverRequests = AtomicInteger(0)
        val png = byteArrayOf(1, 2, 3, 4)
        val store = klipperStore(
            coverRequests,
            """[{"id":31,"filename":"Cube.gcode","print_name":"Cube","thumbnail_path":"archives/31/thumbnail.png"},
                {"id":30,"filename":"Old.gcode","thumbnail_path":null}]""",
            png,
        )

        assertFalse(store.state.value.printers.single().isBambuProvider)
        assertContentEquals(png, store.state.value.coverImages["bb-1"])
        assertEquals(0, coverRequests.get())
    }

    @Test
    fun `a running non-Bambu job with no matching archive gets no cover`() = runTest {
        val coverRequests = AtomicInteger(0)
        val store = klipperStore(
            coverRequests,
            """[{"id":31,"filename":"Other.gcode","thumbnail_path":"archives/31/thumbnail.png"}]""",
            byteArrayOf(9),
        )

        assertNull(store.state.value.coverImages["bb-1"])
        assertEquals(0, coverRequests.get())
    }

    @Test
    fun `tool slots of a multi-tool Klipper printer decode and map in tool order`() {
        // A simulated PrintBuddy status, shaped like PrinterStatus.tool_slots in its source.
        val json = """
            {"id":4,"name":"U1","connected":true,"state":"RUNNING",
             "tool_slots":[
               {"id":1,"extruder":"extruder1","nozzle_diameter":"0.6","active":false,
                "filament_present":null,"docked":true,"path_present":null},
               {"id":0,"extruder":"extruder","nozzle_diameter":"0.4","active":true,
                "filament_present":true,"docked":false,"path_present":null}]}
        """.trimIndent()
        val status = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<com.victormanuel.nozzlecast.core.network.BambuddyStatusDto>(json)
        val tools = com.victormanuel.nozzlecast.core.model.BambuddyMapper.mapToolSlots(status.toolSlots)

        assertEquals(listOf(0, 1), tools.map { it.id })
        assertEquals(com.victormanuel.nozzlecast.core.model.ToolSlot(0, "0.4", true, true, false), tools[0])
        assertNull(tools[1].filamentPresent)
        assertEquals(true, tools[1].isDocked)
        assertTrue(com.victormanuel.nozzlecast.core.model.BambuddyMapper.mapToolSlots(null).isEmpty())
    }
}
