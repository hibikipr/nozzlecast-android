package com.victormanuel.nozzlecast.core.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerLabelTests {
    @Test
    fun dieCutTapesFixTheLabelLength() {
        assertEquals(90.0, ServerLabelPrinterStatus(true, "29x90").effectiveLengthMm(50.0))
        assertEquals(29.0, ServerLabelPrinterStatus(true, "62x29").effectiveLengthMm(50.0))
        assertEquals(62.0, ServerLabelPrinterStatus(true, "50").effectiveLengthMm(62.0))
        assertTrue(ServerLabelPrinterStatus(true, "29x90").isDieCutTape)
        assertFalse(ServerLabelPrinterStatus(true, "62").isDieCutTape)
    }

    @Test
    fun requestAndFlagsUseSnakeCase() {
        val body = NozzleCastJson.encodeToString(
            BambuddyLabelPrintRequest(listOf(7), "roll", BambuddyLabelRollSpec("50", 62.0), monochrome = true),
        )
        assertTrue(body.contains("\"spool_ids\":[7]"))
        assertTrue(body.contains("\"length_mm\":62.0"))
        val flags = NozzleCastJson.decodeFromString<BambuddyUiFlagsDto>("""{"label_printer_configured":true,"label_printer_tape":"29x90","x":1}""")
        assertEquals(true, flags.labelPrinterConfigured)
        assertEquals("29x90", flags.labelPrinterTape)
        val job = NozzleCastJson.decodeFromString<BambuddyLabelPrintJobDto>("""{"job_id":"abc","state":"failed","printed":0,"total":1,"error":"no paper"}""")
        assertEquals("no paper", job.error)
    }
}
