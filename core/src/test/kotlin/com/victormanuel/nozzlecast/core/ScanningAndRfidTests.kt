package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.scan.BambuRfidParser
import com.victormanuel.nozzlecast.core.scan.BambuddyMaterials
import com.victormanuel.nozzlecast.core.scan.FilamentCode
import com.victormanuel.nozzlecast.core.scan.FilamentCodeKind
import com.victormanuel.nozzlecast.core.scan.FilamentLabelReader
import com.victormanuel.nozzlecast.core.scan.FilamentLookupService
import com.victormanuel.nozzlecast.core.scan.FilamentTitleParser
import com.victormanuel.nozzlecast.core.scan.InMemoryLookupCacheStorage
import com.victormanuel.nozzlecast.core.scan.OfdClient
import com.victormanuel.nozzlecast.core.scan.SpoolmanDbCommunityClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScanningAndRfidTests {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun `FilamentCode canonicalizes GTINs, validates checksums, classifies SKUs, and extracts barcodes`() {
        assertEquals("7501055300075", FilamentCode.canon("07501055300075"))
        assertEquals("0", FilamentCode.canon("000"))

        val (gtinCode, gtinKind) = FilamentCode.classify("06938936716785")
        assertEquals(FilamentCodeKind.GTIN, gtinKind)
        assertEquals("6938936716785", gtinCode)

        val (skuCode, skuKind) = FilamentCode.classify("gfa00-b08")
        assertEquals(FilamentCodeKind.SKU, skuKind)
        assertEquals("GFA00-B08", skuCode)

        val ocrText = """
            Panchroma Matte
            EAN: 6938936716785
            SKU: CA02029
        """.trimIndent()
        assertEquals("6938936716785", FilamentCode.extractBarcode(ocrText))
    }

    @Test
    fun `FilamentLabelReader skips Amazon FNSKU, prioritizes GTINs and SKUs, parses dual colors and effects`() {
        val reading = FilamentLabelReader.Reading(
            text = """
                Panchroma DUAL / MATTE
                FOGGY ORANGE
                (GREY-ORANGE)
                SKU:
                CA02029
                1000g 1.75mm
            """.trimIndent(),
            barcodes = listOf("X004AR68I3", "6938936716785"),
        )
        assertTrue(FilamentLabelReader.isAmazonStockCode("X004AR68I3"))
        assertEquals(listOf("6938936716785", "CA02029"), FilamentLabelReader.codeCandidates(reading))
        assertEquals("dual-color", FilamentLabelReader.effect(reading.text))

        val labelColor = FilamentLabelReader.color(reading.text)
        assertEquals("Foggy Orange", labelColor.name)
        assertEquals(listOf("808080", "FF7F00"), labelColor.partHexes)

        val split = FilamentLabelReader.split("PolyLite™ PLA Pro Blue", color = "Blue", material = "PLA")
        assertEquals("Blue" to "PolyLite Pro", split)
        assertNull(FilamentLabelReader.split("Dark Red", color = "Red", material = "PLA"))
    }

    @Test
    fun `FilamentTitleParser extracts brand, CF material promotion, colors, temps, and weight`() {
        val parsed = FilamentTitleParser.parse("eSUN PETG Carbon Fiber Translucent Blue #1122AA 230-260°C 1kg")
        assertEquals("eSUN", parsed.brand)
        assertEquals("PETG-CF", parsed.material)
        assertTrue(parsed.subtype?.contains("Carbon Fiber") == true)
        assertEquals("Translucent Blue", parsed.colorName)
        assertEquals("1122AAFF", parsed.rgba)
        assertEquals(230, parsed.nozzleTempMin)
        assertEquals(260, parsed.nozzleTempMax)
        assertEquals(1000, parsed.labelWeightGrams)
        assertEquals("PA-CF", BambuddyMaterials.canonical("pa6-cf"))
    }

    @Test
    fun `OfdClient, SpoolmanDbCommunityClient, and FilamentLookupService merge hits and handle errors`() = runTest {
        val ofdJson = """
            {
              "brands": [{"id": "b1", "name": "Polymaker"}],
              "filaments": [{"id": "f1", "name": "PolyLite PLA Pro", "brand_id": "b1", "material": "PLA", "min_print_temperature": 190, "max_print_temperature": 230}],
              "variants": [{"id": "v1", "name": "Blue", "color_hex": "#0055FF", "filament_id": "f1"}],
              "sizes": [{"gtin": "06938936716785", "article_number": "PM-BLUE-1K", "variant_id": "v1", "filament_weight": 1000}]
            }
        """.trimIndent()
        val smdbJson = """
            [
              {
                "manufacturer": "Polymaker",
                "name": "PLA Pro Blue",
                "material": "PLA",
                "weight": 5000,
                "diameter": 2.85,
                "color_hex": "#111111",
                "eans": ["6938936716785"],
                "codes": ["SM-BLUE"]
              },
              {
                "manufacturer": "Polymaker",
                "name": "PLA Pro Blue",
                "material": "PLA",
                "weight": 1000,
                "diameter": 1.75,
                "color_hex": "#0055FF",
                "finish": "matte",
                "eans": ["6938936716785"],
                "codes": ["SM-BLUE"],
                "extruder_temp_range": [195, 225]
              }
            ]
        """.trimIndent()

        var failOfd = false
        var failSmdb = false
        val ofdClient = OfdClient(
            httpClient = HttpClient(
                MockEngine {
                    if (failOfd) {
                        respond("err", HttpStatusCode.InternalServerError)
                    } else {
                        respond(ofdJson, HttpStatusCode.OK, jsonHeaders)
                    }
                },
            ),
            cacheStorage = InMemoryLookupCacheStorage(),
        )
        val smdbClient = SpoolmanDbCommunityClient(
            httpClient = HttpClient(
                MockEngine {
                    if (failSmdb) {
                        respond("err", HttpStatusCode.InternalServerError)
                    } else {
                        respond(smdbJson, HttpStatusCode.OK, jsonHeaders)
                    }
                },
            ),
            cacheStorage = InMemoryLookupCacheStorage(),
        )
        val service = FilamentLookupService(ofdClient, smdbClient)

        val outcome = service.lookup("6938936716785")
        assertTrue(outcome.found)
        assertEquals("ofd", outcome.source)
        assertEquals("Polymaker", outcome.result.brand)
        assertEquals("PLA", outcome.result.material)
        assertEquals("#0055FF", outcome.result.colorHex)
        assertEquals(1000, outcome.result.netWeightGrams)
        assertEquals("matte", outcome.result.effectType) // filled from SpoolmanDB 1.75mm 1kg entry

        // SKU lookup prefers 1.75mm / 1000g over 2.85mm / 5000g
        val skuOutcome = service.lookup("SM-BLUE")
        assertTrue(skuOutcome.found)
        assertEquals("spoolmandb-community", skuOutcome.source)
        assertEquals(1000, skuOutcome.result.netWeightGrams)

        // Label analysis applies box printed weight and explicit color split
        val analyzed = service.analyze(
            FilamentLabelReader.Reading(
                text = "COLOR: Blue\n250g\nEAN: 6938936716785",
                barcodes = listOf("X004AR68I3"),
            ),
        )
        assertTrue(analyzed.found)
        assertEquals(250, analyzed.result.netWeightGrams)

        // Fresh failing uncached service distinguishes network errors
        failOfd = true
        failSmdb = true
        val failingService = FilamentLookupService(
            OfdClient(HttpClient(MockEngine { respond("down", HttpStatusCode.ServiceUnavailable) }), InMemoryLookupCacheStorage()),
            SpoolmanDbCommunityClient(HttpClient(MockEngine { respond("down", HttpStatusCode.ServiceUnavailable) }), InMemoryLookupCacheStorage()),
        )
        val errOutcome = failingService.lookup("6938936716785")
        assertFalse(errOutcome.found)
        assertEquals("error", errOutcome.source)
        assertNotNull(errOutcome.lookupError)
    }

    @Test
    fun `FilamentLabelReader reads all-digit Bambu Filament Code only when labelled`() {
        // Value on the same line as the bilingual label
        assertEquals(
            listOf("30603"),
            FilamentLabelReader.filamentCodes("PETG Basic\nFilament Code (耗材编码) 30603\nNet Weight (净重) 1 kg"),
        )

        // OCR returns the label column and the value column as separate blocks,
        // with the CJK text garbled by the Latin recognizer
        val columns = """
            PETG Basic
            Diameter (H)
            Printing Temp (TEDE)
            Net Weight (#)
            Filament Code (#MHB)
            Drying Conditions (HHE)
            1.75 ± 0.03 mm
            230 - 260°C
            1 kg
            30502
            65°C, 8 H
            Green
        """.trimIndent()
        assertEquals(listOf("30502"), FilamentLabelReader.filamentCodes(columns))

        // GTIN candidates stay ahead of the filament code
        assertEquals(
            listOf("6937285510174", "30502"),
            FilamentLabelReader.codeCandidates(
                FilamentLabelReader.Reading(text = columns, barcodes = listOf("6937285510174")),
            ),
        )

        // Without the label, bare numbers never become candidates
        val unlabelled = FilamentLabelReader.Reading(text = "PLA Basic\n30502\n1.75 mm 230 C")
        assertEquals(emptyList(), FilamentLabelReader.filamentCodes(unlabelled.text))
        assertEquals(emptyList(), FilamentLabelReader.codeCandidates(unlabelled))
    }

    @Test
    fun `FilamentLookupService resolves a Bambu box by Filament Code when its barcode is unknown`() = runTest {
        val ofdJson = """
            {
              "brands": [{"id": "b1", "name": "Bambu Lab"}],
              "filaments": [{"id": "f1", "name": "PETG Basic", "brand_id": "b1", "material": "PETG", "min_print_temperature": 230, "max_print_temperature": 260}],
              "variants": [{"id": "v1", "name": "Reflex Blue", "color_hex": "#2140B4", "filament_id": "f1"}],
              "sizes": [{"gtin": "6937285509765", "article_number": "30603", "variant_id": "v1", "filament_weight": 1000}]
            }
        """.trimIndent()
        val service = FilamentLookupService(
            OfdClient(HttpClient(MockEngine { respond(ofdJson, HttpStatusCode.OK, jsonHeaders) }), InMemoryLookupCacheStorage()),
            SpoolmanDbCommunityClient(HttpClient(MockEngine { respond("[]", HttpStatusCode.OK, jsonHeaders) }), InMemoryLookupCacheStorage()),
        )

        val outcome = service.analyze(
            FilamentLabelReader.Reading(
                text = "PETG Basic\nFilament Code (#MHB)\n1 kg\n30603\nReflex Blue",
                barcodes = listOf("850081448143"),
            ),
        )

        assertTrue(outcome.found)
        assertEquals("ofd", outcome.source)
        assertEquals("Bambu Lab", outcome.result.brand)
        assertEquals("PETG", outcome.result.material)
        assertEquals("Reflex Blue", outcome.result.colorName)
        assertEquals("#2140B4", outcome.result.colorHex)
        assertEquals("30603", outcome.result.matchedCode)
        assertTrue(outcome.result.matchedCodeIsSku)
    }

    @Test
    fun `BambuRfidParser derives 16 HKDF keys and decodes dual-color Bambu 1K MIFARE blocks`() {
        val uid = byteArrayOf(0x04, 0xA3.toByte(), 0x9B.toByte(), 0x2E)
        val keys1 = BambuRfidParser.deriveSectorKeys(uid)
        val keys2 = BambuRfidParser.deriveSectorKeys(uid)
        assertEquals(16, keys1.size)
        assertTrue(keys1.all { it.size == 6 })
        assertTrue(keys1[0].contentEquals(keys2[0]))
        assertFalse(keys1[0].contentEquals(keys1[1]))

        fun asciiBlock(s: String): ByteArray {
            val out = ByteArray(16)
            val bytes = s.toByteArray(Charsets.US_ASCII)
            System.arraycopy(bytes, 0, out, 0, minOf(bytes.size, 16))
            return out
        }

        val block1 = ByteArray(16).apply {
            "A01-D0".toByteArray(Charsets.US_ASCII).copyInto(this, 0)
            "GFA02".toByteArray(Charsets.US_ASCII).copyInto(this, 8)
        }
        val block2 = asciiBlock("PLA")
        val block4 = asciiBlock("PLA Silk Dual")
        val block5 = ByteArray(16).apply {
            // Color FF0000FF, weight 1000g LE, diameter 1.75f LE
            this[0] = 0xFF.toByte()
            this[1] = 0x00
            this[2] = 0x00
            this[3] = 0xFF.toByte()
            this[4] = (1000 and 0xFF).toByte()
            this[5] = ((1000 ushr 8) and 0xFF).toByte()
            ByteBuffer.wrap(this, 8, 4).order(ByteOrder.LITTLE_ENDIAN).putFloat(1.75f)
        }
        val block6 = ByteArray(16).apply {
            // dry=55C, time=8h, bed=55C, max=240C, min=210C
            ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0, 55)
                putShort(2, 8)
                putShort(6, 55)
                putShort(8, 240)
                putShort(10, 210)
            }
        }
        val block9 = ByteArray(16) { (it + 1).toByte() }
        val block16 = ByteArray(16).apply {
            // Header 0x02 0x00, count = 2, reversed RGBA for 0050FFFF -> FF FF 50 00
            this[0] = 0x02
            this[1] = 0x00
            this[2] = 0x02
            this[3] = 0x00
            this[4] = 0xFF.toByte()
            this[5] = 0xFF.toByte()
            this[6] = 0x50
            this[7] = 0x00
        }

        val parsed = BambuRfidParser.parseBlocks(
            uidBytes = uid,
            blocks = mapOf(
                1 to block1,
                2 to block2,
                4 to block4,
                5 to block5,
                6 to block6,
                9 to block9,
                16 to block16,
            ),
        )
        assertNotNull(parsed)
        assertEquals("04A39B2E", parsed.tagUid)
        assertEquals("GFA02", parsed.materialId)
        assertEquals("PLA", parsed.filamentType)
        assertEquals(1000, parsed.spoolWeightGrams)
        assertEquals(210, parsed.minHotendTempC)
        assertEquals(240, parsed.maxHotendTempC)
        assertEquals(listOf("FF0000", "0050FF"), parsed.extraColorHexes)

        val scanned = parsed.toScannedResult()
        assertEquals("Bambu Lab", scanned.brand)
        assertEquals("PLA", scanned.material)
        assertEquals("Silk Dual", scanned.subtype)
        assertEquals("dual-color", scanned.effectType)
        assertEquals("#FF0000", scanned.colorHex)
        assertEquals("FF0000,0050FF", scanned.createExtras.extraColors)
        assertEquals("04A39B2E", scanned.tagUid)
        assertEquals("GFA02", scanned.createExtras.slicerFilament)
        assertEquals("Bambu PLA Silk Dual", scanned.createExtras.slicerFilamentName)
    }
}
