package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.MeasuredWeight
import com.victormanuel.nozzlecast.core.model.WeightUnit
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddySpoolDto
import com.victormanuel.nozzlecast.core.network.BambuddySpoolUpdateBody
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.SpoolCreateExtras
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SpoolWeightTests {
    @Test
    fun `measured weight minus the empty spool gives remaining and weight_used`() {
        // Bambuddy's form: 1000 g label + 250 g empty spool, scale reads 250 g -> nothing left.
        assertEquals(0.0, MeasuredWeight.remainingGrams(250.0, 250, 1000))
        assertEquals(1000.0, MeasuredWeight.usedGrams(250.0, 250, 1000))

        assertEquals(562.5, MeasuredWeight.remainingGrams(812.5, 250, 1000))
        assertEquals(437.5, MeasuredWeight.usedGrams(812.5, 250, 1000))
    }

    @Test
    fun `readings outside the possible range clamp instead of going negative`() {
        assertEquals(0.0, MeasuredWeight.remainingGrams(100.0, 250, 1000))
        assertEquals(1000.0, MeasuredWeight.usedGrams(100.0, 250, 1000))
        assertEquals(1000.0, MeasuredWeight.remainingGrams(1400.0, 250, 1000))
        assertEquals(0.0, MeasuredWeight.usedGrams(1400.0, 250, 1000))
    }

    @Test
    fun `ounces convert to grams and grams stay the default`() {
        assertEquals(WeightUnit.GRAMS, WeightUnit.fromStorage(null))
        assertEquals(WeightUnit.GRAMS, WeightUnit.fromStorage("stone"))
        assertEquals(WeightUnit.OUNCES, WeightUnit.fromStorage("oz"))

        assertEquals(812.0, WeightUnit.GRAMS.parseToGrams(" 812 "))
        assertEquals(283.49523125, WeightUnit.OUNCES.parseToGrams("10")!!, 1e-9)
        assertEquals(WeightUnit.OUNCES.parseToGrams("28.6"), WeightUnit.OUNCES.parseToGrams("28,6"))
        assertNull(WeightUnit.GRAMS.parseToGrams(""))
        assertNull(WeightUnit.GRAMS.parseToGrams("-5"))
        assertNull(WeightUnit.GRAMS.parseToGrams("abc"))

        assertEquals("750", WeightUnit.GRAMS.format(749.6))
        assertEquals("35.3", WeightUnit.OUNCES.format(1000.0))
        // 28.6 oz on the scale, 250 g empty spool, 1000 g label.
        val measured = WeightUnit.OUNCES.parseToGrams("28.6")!!
        assertEquals(439.2, MeasuredWeight.usedGrams(measured, 250, 1000))
    }

    @Test
    fun `mapSpool keeps core_weight for built-in inventory only`() {
        val dto = BambuddySpoolDto(id = 1, material = "PLA", labelWeight = 1000, weightUsed = 100.0, coreWeight = 250)
        fun map(backend: InventoryBackend) = BambuddyMapper.mapSpool(
            dto = dto,
            assignment = null,
            locationNames = emptyMap(),
            colorCatalog = emptyMap(),
            lowStockThreshold = 20.0,
            backend = backend,
        )
        assertEquals(250, map(InventoryBackend.BUILT_IN).coreWeightGrams)
        assertNull(map(InventoryBackend.SPOOLMAN).coreWeightGrams)
        assertNull(
            BambuddyMapper.mapSpool(
                dto = dto.copy(coreWeight = null),
                assignment = null,
                locationNames = emptyMap(),
                colorCatalog = emptyMap(),
                lowStockThreshold = 20.0,
            ).coreWeightGrams,
        )
    }

    @Test
    fun `spool update sends weight_used only when a weight was measured`() = runTest {
        val bodies = mutableListOf<JsonObject>()
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val client = BambuddyApiClient(
            baseUrl = "https://bambuddy.test",
            apiKey = "test-key",
            inventory = InventoryBackend.BUILT_IN,
            httpClient = HttpClient(
                MockEngine { request ->
                    assertEquals(HttpMethod.Patch, request.method)
                    assertEquals("/api/v1/inventory/spools/7", request.url.encodedPath)
                    bodies.add(NozzleCastJson.parseToJsonElement((request.body as TextContent).text).jsonObject)
                    respond("""{"id":7,"material":"PLA"}""", HttpStatusCode.OK, jsonHeaders)
                },
            ),
        )

        client.updateSpool(7, BambuddySpoolUpdateBody(labelWeight = 1000, weightUsed = 437.5))
        client.updateSpool(7, BambuddySpoolUpdateBody(labelWeight = 1000))

        assertEquals(437.5, bodies[0]["weight_used"]?.jsonPrimitive?.doubleOrNull)
        assertFalse(bodies[1].containsKey("weight_used"))
    }

    @Test
    fun `new spool sends weight_used and core_weight for built-in, neither for Spoolman`() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        suspend fun createdBody(backend: InventoryBackend): JsonObject {
            var body = JsonObject(emptyMap())
            val client = BambuddyApiClient(
                baseUrl = "https://bambuddy.test",
                apiKey = "test-key",
                inventory = backend,
                httpClient = HttpClient(
                    MockEngine { request ->
                        body = NozzleCastJson.parseToJsonElement((request.body as TextContent).text).jsonObject
                        respond("""{"id":7,"material":"PLA"}""", HttpStatusCode.OK, jsonHeaders)
                    },
                ),
            )
            client.createSpool(
                material = "PLA",
                colorName = "Cyan",
                rgba = "0086D6FF",
                brand = "Bambu Lab",
                labelWeight = 1000,
                extras = SpoolCreateExtras(coreWeight = 180, weightUsed = 437.5),
            )
            return body
        }

        val builtIn = createdBody(InventoryBackend.BUILT_IN)
        assertEquals(437.5, builtIn["weight_used"]?.jsonPrimitive?.doubleOrNull)
        assertEquals(180.0, builtIn["core_weight"]?.jsonPrimitive?.doubleOrNull)

        val spoolman = createdBody(InventoryBackend.SPOOLMAN)
        assertFalse(spoolman.containsKey("weight_used"))
        assertFalse(spoolman.containsKey("core_weight"))
    }

    @Test
    fun `switching unit converts the typed value instead of reinterpreting it`() {
        assertEquals("35.27", WeightUnit.convertText("1000", WeightUnit.GRAMS, WeightUnit.OUNCES))
        assertEquals("1000", WeightUnit.convertText("35.27", WeightUnit.OUNCES, WeightUnit.GRAMS))
        assertEquals("8.82", WeightUnit.convertText("250", WeightUnit.GRAMS, WeightUnit.OUNCES))
        assertEquals("250", WeightUnit.convertText("8.82", WeightUnit.OUNCES, WeightUnit.GRAMS))
        assertEquals("16", WeightUnit.OUNCES.formatInput(16 * WeightUnit.GRAMS_PER_OUNCE))
        assertEquals("", WeightUnit.convertText("", WeightUnit.GRAMS, WeightUnit.OUNCES))
        assertEquals("812", WeightUnit.convertText("812", WeightUnit.GRAMS, WeightUnit.GRAMS))
        // Every whole-gram value comes back unchanged after a trip through ounces.
        for (grams in 0..3000) {
            val oz = WeightUnit.convertText(grams.toString(), WeightUnit.GRAMS, WeightUnit.OUNCES)
            assertEquals(grams.toString(), WeightUnit.convertText(oz, WeightUnit.OUNCES, WeightUnit.GRAMS))
        }
    }

    @Test
    fun `remaining weight is read from weight_used and written back the same way`() {
        val dto = BambuddySpoolDto(id = 1, material = "PETG", labelWeight = 1000, weightUsed = 530.4, coreWeight = 250)
        val spool = BambuddyMapper.mapSpool(
            dto = dto,
            assignment = null,
            locationNames = emptyMap(),
            colorCatalog = emptyMap(),
            lowStockThreshold = 20.0,
        )
        assertEquals(530.4, spool.usedWeightGrams)
        assertEquals(469.6, spool.exactRemainingGrams!!, 1e-9)
        assertEquals(530.0, MeasuredWeight.usedFromRemaining(470.0, 1000))
        assertEquals(0.0, MeasuredWeight.usedFromRemaining(1200.0, 1000))
        assertEquals(0.0, MeasuredWeight.remainingFromUsed(1500.0, 1000))
        assertNull(
            BambuddyMapper.mapSpool(
                dto = dto.copy(weightUsed = null),
                assignment = null,
                locationNames = emptyMap(),
                colorCatalog = emptyMap(),
                lowStockThreshold = 20.0,
            ).exactRemainingGrams,
        )
    }
}
