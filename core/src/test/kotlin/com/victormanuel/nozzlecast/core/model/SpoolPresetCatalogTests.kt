package com.victormanuel.nozzlecast.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpoolPresetCatalogTests {
    private fun row(model: String, size: String, code: String? = "c", name: String? = "n") =
        SpoolModelPresetRow(model, size, code, name)

    @Test
    fun settingIdFollowsBambusDerivation() {
        assertEquals("GFSA00", SpoolPresetCatalog.settingId("GFA00"))
        assertEquals("GFSA00", SpoolPresetCatalog.settingId("GFSA00"))
        assertEquals("GFSNLS03", SpoolPresetCatalog.settingId("GFSNL03"))
        assertEquals("custom", SpoolPresetCatalog.settingId("custom"))
    }

    @Test
    fun builtinFilamentIsDroppedWhenTheCloudAlreadyListsIt() {
        val options = SpoolPresetCatalog.options(
            cloud = listOf(
                CloudPresetEntry("GFSA00", "Bambu PLA Basic @BBL X1C", "GFA00", false),
                CloudPresetEntry("PFUS1", "Mine", null, true),
            ),
            local = listOf(5 to "Imported"),
            builtin = listOf("GFA00" to "Bambu PLA Basic", "GFB01" to "Bambu ABS", "GFL99" to "Generic PLA"),
        )
        assertEquals(
            listOf("Bambu PLA Basic @BBL X1C", "Mine (Custom)", "Imported", "Bambu ABS", "Generic PLA"),
            options.map { it.name },
        )
        assertEquals("5", options.first { it.source == SpoolPresetOption.Source.LOCAL }.code)
    }

    @Test
    fun suggestionNeedsTheModelAfterBblAndAWordBoundary() {
        assertTrue(SpoolPresetCatalog.isSuggested("Bambu PLA Basic @BBL X1C 0.4 nozzle", "X1C"))
        assertTrue(SpoolPresetCatalog.isSuggested("Bambu PLA @BBL X1C", "x1c"))
        assertFalse(SpoolPresetCatalog.isSuggested("Bambu PLA @BBL X1C 0.4 nozzle", "X1"))
        assertFalse(SpoolPresetCatalog.isSuggested("Generic PLA", "X1C"))
        assertFalse(SpoolPresetCatalog.isSuggested("Bambu PLA @BBL X1C", ""))
    }

    @Test
    fun replacingKeepsOtherRowsAndThePositionOfTheReplacedOne() {
        val rows = listOf(row("X1C", "0.4"), row("P1S", "0.4"), row("H2D", "0.6"))
        val pick = SpoolPresetOption("GFSA00", "PLA", SpoolPresetOption.Source.CLOUD)
        val result = SpoolPresetCatalog.rowsReplacing(rows, "P1S", "0.4", pick)
        assertEquals(listOf("X1C", "P1S", "H2D"), result.map { it.printerModel })
        assertEquals("GFSA00", result[1].slicerFilament)
        assertEquals(listOf("X1C", "H2D"), SpoolPresetCatalog.rowsReplacing(rows, "P1S", "0.4", null).map { it.printerModel })
        assertEquals(4, SpoolPresetCatalog.rowsReplacing(rows, "A1", "0.4", pick).size)
    }

    @Test
    fun nozzleSizeComesFromThePresetName() {
        assertEquals("0.4", SpoolPresetCatalog.nozzleSizeInPresetName("Bambu PLA Basic @BBL H2C 0.4 nozzle"))
        assertEquals("0.2", SpoolPresetCatalog.nozzleSizeInPresetName("PLA 0.2mm Nozzle"))
        assertNull(SpoolPresetCatalog.nozzleSizeInPresetName("Generic PLA"))
    }

    @Test
    fun nozzleSizesAddStoredNonStandardSizes() {
        val sizes = SpoolPresetCatalog.nozzleSizes("X1C", listOf(row("X1C", "1.0"), row("P1S", "0.5"), row("X1C", "")))
        assertEquals(listOf("0.2", "0.4", "0.6", "0.8", "1.0"), sizes)
    }

    @Test
    fun movingCarriesThePresetAndReplacesATargetRow() {
        val rows = listOf(row("X1C", "", "a"), row("P1S", "0.4", "b"), row("X1C", "0.4", "old"))
        val moved = SpoolPresetCatalog.rowsMoving(rows, "X1C", "", "0.4")
        assertEquals(listOf("X1C" to "0.4", "P1S" to "0.4"), moved.map { it.printerModel to it.nozzleDiameter })
        assertEquals("a", moved.first().slicerFilament)
        assertEquals(rows, SpoolPresetCatalog.rowsMoving(rows, "X1C", "0.2", "0.6"))
        assertEquals(rows, SpoolPresetCatalog.rowsMoving(rows, "X1C", "0.4", "0.4"))
    }
}
