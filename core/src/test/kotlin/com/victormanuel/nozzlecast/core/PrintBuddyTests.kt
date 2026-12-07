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

    @Test
    fun `a cover 404 is remembered and not requested again`() = runTest {
        val coverRequests = AtomicInteger(0)
        val http = HttpClient(
            MockEngine { req ->
                when (req.url.encodedPath) {
                    "/api/v1/auth/me" -> respond("""{"username":"vic","permissions":["printers:read"]}""", HttpStatusCode.OK, jsonHeaders)
                    "/api/v1/printers/" -> respond(
                        """[{"id":1,"name":"Voron","model":"Voron 2.4","provider":"moonraker"}]""",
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

        assertFalse(store.state.value.printers.single().isBambuProvider)
        assertNull(store.state.value.coverImages["bb-1"])
        assertEquals(1, coverRequests.get())
    }
}
