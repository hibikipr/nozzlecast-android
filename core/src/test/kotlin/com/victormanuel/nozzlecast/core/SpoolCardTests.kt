package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.scan.SlotCandidate
import com.victormanuel.nozzlecast.core.scan.SlotSuggestion
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SpoolCardTests {
    @Test
    fun `spool link round-trips and tolerates case and trailing parts`() {
        assertEquals("nozzlecast://spool/bb-214", SpoolDeepLink.url("bb-214"))
        assertEquals("bb-214", SpoolDeepLink.spoolId("nozzlecast://spool/bb-214"))
        assertEquals("bb-214", SpoolDeepLink.spoolId("  NozzleCast://SPOOL/bb-214/extra?x=1#y "))
        assertEquals("a/b c+d", SpoolDeepLink.spoolId(SpoolDeepLink.url("a/b c+d")))
    }

    @Test
    fun `other payloads are not spool links`() {
        assertNull(SpoolDeepLink.spoolId("4006381333931"))
        assertNull(SpoolDeepLink.spoolId("https://example.com/spool/1"))
        assertNull(SpoolDeepLink.spoolId("nozzlecast://printer/bb-1"))
        assertNull(SpoolDeepLink.spoolId("nozzlecast://spool/"))
        assertNull(SpoolDeepLink.spoolId("nozzlecast://spool/%ZZ"))
    }

    @Test
    fun `display number only for Bambuddy ids`() {
        assertEquals("214", SpoolDeepLink.displayNumber("bb-214"))
        assertNull(SpoolDeepLink.displayNumber("mock-1"))
        assertNull(SpoolDeepLink.displayNumber("bb-"))
        assertNull(SpoolDeepLink.displayNumber("bb-2x"))
    }

    private fun slot(tray: Int, hex: String?, material: String? = "PLA Basic", loaded: Boolean = true, assigned: String? = null, printer: String = "bb-1") =
        SlotCandidate(printer, 0, tray, loaded, assigned, material, hex)

    @Test
    fun `suggests only loaded unassigned slots with the same family and a close colour`() {
        val ranked = SlotSuggestion.rank(
            listOf(
                slot(0, "555555FF"),
                slot(1, "000000FF"),
                slot(2, "515151FF", material = "PETG"),
                slot(3, "515151FF", assigned = "bb-9"),
                slot(4, "515151FF", loaded = false),
                slot(5, null),
                slot(6, "515151FF"),
            ),
            spoolMaterial = "PLA",
            spoolColorHex = "#515151",
            sameFamily = MaterialFamily::same,
        )
        assertEquals(listOf(6, 0), ranked.map { it.trayIndex })
    }

    @Test
    fun `colour distance ignores alpha and rejects bad hex`() {
        assertNotNull(SlotSuggestion.colorDistance("#FF0000", "FF0000AA"))
        assertEquals(0.0, SlotSuggestion.colorDistance("#FF0000", "FF0000AA"))
        assertNull(SlotSuggestion.colorDistance("red", "#FF0000"))
    }
}
