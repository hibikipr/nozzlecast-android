package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.HMSError
import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.model.PrintVerdict
import com.victormanuel.nozzlecast.core.model.PrinterIdNormalizer
import com.victormanuel.nozzlecast.core.model.RemainingTimeTrust
import com.victormanuel.nozzlecast.core.model.ShoppingListItem
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.SpoolCreateExtras
import com.victormanuel.nozzlecast.core.network.TagLinkOrigin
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpoolTagAndModelTests {
    private data class RecordedRequest(
        val method: HttpMethod,
        val path: String,
        val body: JsonObject,
    )

    private val dummySpoolJson = """{"id":7,"material":"PLA"}"""

    private fun recordingClient(
        inventory: InventoryBackend,
        recorded: MutableList<RecordedRequest>,
    ): BambuddyApiClient {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val engine = MockEngine { request ->
            val raw = (request.body as? TextContent)?.text ?: "{}"
            val json = runCatching { NozzleCastJson.parseToJsonElement(raw).jsonObject }.getOrDefault(JsonObject(emptyMap()))
            recorded.add(RecordedRequest(request.method, request.url.encodedPath, json))
            respond(dummySpoolJson, HttpStatusCode.OK, jsonHeaders)
        }
        return BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "test-key",
            inventory = inventory,
            httpClient = HttpClient(engine),
        )
    }

    @Test
    fun `builtIn new spool and tag link send kiosk fields`() = runTest {
        val requests = mutableListOf<RecordedRequest>()
        val client = recordingClient(InventoryBackend.BUILT_IN, requests)

        client.createSpool(
            material = "PLA",
            colorName = "Cyan",
            rgba = "0086D6FF",
            brand = "Bambu Lab",
            labelWeight = 1000,
            extras = SpoolCreateExtras(
                subtype = "Basic",
                coreWeight = 250,
                slicerFilament = "GFA00",
                slicerFilamentName = "Bambu PLA Basic",
                nozzleTempMin = 190,
                nozzleTempMax = 230,
            ),
        )
        client.linkTag(
            spoolId = 7,
            tagUid = "865947E2",
            trayUuid = "36B6C12DB3DA4A39A50C275F510BD399",
            origin = TagLinkOrigin.NEW_SPOOL,
        )

        assertEquals(2, requests.size)
        assertEquals(250, requests[0].body["core_weight"]?.jsonPrimitive?.intOrNull)
        assertEquals("Cyan", requests[0].body["color_name"]?.jsonPrimitive?.content)
        assertEquals(HttpMethod.Patch, requests[1].method)
        assertEquals("/api/v1/inventory/spools/7/link-tag", requests[1].path)
        assertEquals("bambulab", requests[1].body["tag_type"]?.jsonPrimitive?.content)
        assertEquals("spoolbuddy", requests[1].body["data_origin"]?.jsonPrimitive?.content)
    }

    @Test
    fun `builtIn link to existing spool uses generic and nfc_link`() = runTest {
        val requests = mutableListOf<RecordedRequest>()
        val client = recordingClient(InventoryBackend.BUILT_IN, requests)

        client.linkTag(
            spoolId = 7,
            tagUid = "04A2B3C4",
            trayUuid = null,
            origin = TagLinkOrigin.EXISTING_SPOOL,
        )

        assertEquals(1, requests.size)
        assertEquals("generic", requests[0].body["tag_type"]?.jsonPrimitive?.content)
        assertEquals("nfc_link", requests[0].body["data_origin"]?.jsonPrimitive?.content)
        assertFalse(requests[0].body.containsKey("tray_uuid"))
    }

    @Test
    fun `spoolman omits core_weight and sends plain tag payload`() = runTest {
        val requests = mutableListOf<RecordedRequest>()
        val client = recordingClient(InventoryBackend.SPOOLMAN, requests)

        client.createSpool(
            material = "PLA",
            colorName = "Cyan",
            rgba = "0086D6FF",
            brand = "Bambu Lab",
            labelWeight = 1000,
            extras = SpoolCreateExtras(
                coreWeight = 250,
                coreWeightCatalogId = 4,
                slicerFilament = "GFA00",
            ),
        )
        client.linkTag(
            spoolId = 7,
            tagUid = "865947E2",
            trayUuid = "36B6C12DB3DA4A39A50C275F510BD399",
            origin = TagLinkOrigin.NEW_SPOOL,
        )

        assertEquals(2, requests.size)
        assertFalse(requests[0].body.containsKey("core_weight"))
        assertFalse(requests[0].body.containsKey("core_weight_catalog_id"))
        assertEquals("GFA00", requests[0].body["slicer_filament"]?.jsonPrimitive?.content)
        assertEquals("/api/v1/spoolman/inventory/spools/7/tag", requests[1].path)
        assertEquals(setOf("tag_uid", "tray_uuid"), requests[1].body.keys)
    }

    @Test
    fun `unnamed colour omits color_name instead of sending empty string`() = runTest {
        val requests = mutableListOf<RecordedRequest>()
        val client = recordingClient(InventoryBackend.BUILT_IN, requests)

        client.createSpool(
            material = "PLA",
            colorName = "",
            rgba = "123456FF",
            brand = "Bambu Lab",
            labelWeight = 1000,
        )

        assertFalse(requests[0].body.containsKey("color_name"))
        assertEquals("123456FF", requests[0].body["rgba"]?.jsonPrimitive?.content)
    }

    @Test
    fun `setVerdict sends explicit json null when clearing verdict`() = runTest {
        val requests = mutableListOf<RecordedRequest>()
        val client = recordingClient(InventoryBackend.BUILT_IN, requests)

        client.setVerdict(archiveId = 12, runId = 99, verdict = null)
        client.setVerdict(archiveId = 12, runId = null, verdict = PrintVerdict.GOOD)

        assertEquals(JsonNull, requests[0].body["user_verdict"])
        assertEquals(99, requests[0].body["run_id"]?.jsonPrimitive?.intOrNull)
        assertEquals("good", requests[1].body["user_verdict"]?.jsonPrimitive?.content)
        assertEquals("dialog", requests[1].body["user_verdict_source"]?.jsonPrimitive?.content)
        assertFalse(requests[1].body.containsKey("run_id"))
    }

    @Test
    fun `HMS error tier, level, and dashedCode rules match Bambuddy`() {
        val error = HMSError(fullCode = "0500050000010007", severity = 1)
        val warning = HMSError(fullCode = "0500050000010008", severity = 2)
        val advisory = HMSError(fullCode = "0500050000010009", severity = 3)
        val invalid = HMSError(fullCode = "bad", severity = 0)

        assertEquals(HMSError.Tier.ERROR, error.tier)
        assertEquals(HMSError.Tier.WARNING, warning.tier)
        assertNull(advisory.tier)
        assertNull(invalid.tier)
        assertEquals("0500-0500-0001-0007", error.dashedCode)
        assertEquals("HMS 0500-0500-0001-0007", error.displayCode)
        assertNull(invalid.dashedCode)
        assertEquals("bad", invalid.displayCode)
    }

    @Test
    fun `MaterialFamily, RemainingTimeTrust, ShoppingListItem, and PrinterIdNormalizer`() {
        assertTrue(MaterialFamily.same("PLA Matte", "PLA"))
        assertTrue(MaterialFamily.same("PETG-HF", "PETG"))
        assertFalse(MaterialFamily.same("Support for PLA", "PLA"))

        val spool = Spool(
            id = "1",
            material = "PLA",
            subtype = "PLA Basic",
            colorName = "Jade White",
            colorHex = "#FFFFFF",
            brand = "Unknown",
            remainingPercent = 50,
            netWeightGrams = 1000,
            location = SpoolLocation.Storage("Shelf A"),
        )
        assertEquals("PLA Basic", spool.materialWithSubtype)
        assertEquals(500, spool.remainingGrams)

        val item = ShoppingListItem(
            id = "s-1",
            bambuddyId = 1,
            material = "PLA",
            subtype = "PLA Basic",
            brand = null,
            colorName = "jade white",
            quantity = 2,
            status = ShoppingListItem.Status.PENDING,
        )
        assertTrue(item.describes(spool))

        assertFalse(RemainingTimeTrust.isTrustworthy(remainingMinutes = 0.2, progress = 0.1))
        assertTrue(RemainingTimeTrust.isTrustworthy(remainingMinutes = 0.2, progress = 0.96))
        assertTrue(RemainingTimeTrust.isTrustworthy(remainingMinutes = 1.0, progress = 0.05))

        assertEquals("vich2c", PrinterIdNormalizer.normalizedId("Vic H2C"))
        assertEquals("vich2c", PrinterIdNormalizer.normalizedId("vic-h2c"))
    }
}
