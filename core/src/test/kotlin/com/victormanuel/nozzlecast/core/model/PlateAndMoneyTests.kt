package com.victormanuel.nozzlecast.core.model

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlateAndMoneyTests {
    private fun snapshot(bbox: List<Double>?) = PrintableObjectsSnapshot(emptyList(), 0, 0, true, bbox)

    @Test fun positionUsesBboxAndFlipsY() {
        val s = snapshot(listOf(100.0, 100.0, 200.0, 200.0))
        val (x, y) = s.normalizedPosition(PrintableObject(1, "a", 125.0, 125.0, false))!!
        assertEquals(0.25, x, 1e-9)
        assertEquals(0.75, y, 1e-9)
    }

    @Test fun positionFallsBackToDefaultPlateAndClamps() {
        val s = snapshot(null)
        val (x, y) = s.normalizedPosition(PrintableObject(1, "a", 0.0, 256.0, false))!!
        assertEquals(0.08, x, 1e-9)
        assertEquals(0.08, y, 1e-9)
        assertEquals(0.5, s.normalizedPosition(PrintableObject(2, "b", 128.0, 128.0, false))!!.first, 1e-9)
    }

    @Test fun degenerateBboxIsIgnoredAndMissingCoordinatesGiveNull() {
        val s = snapshot(listOf(5.0, 5.0, 5.0, 5.0))
        assertEquals(0.5, s.normalizedPosition(PrintableObject(1, "a", 128.0, 128.0, false))!!.first, 1e-9)
        assertNull(s.normalizedPosition(PrintableObject(2, "b", null, 10.0, false)))
    }

    @Test fun moneyUsesTheServerCurrency() {
        assertEquals("$16.93", MoneyFormat.format(16.93, "USD", Locale.US))
        assertTrue(MoneyFormat.format(16.93, "eur", Locale.US).contains("16.93"))
        assertTrue(MoneyFormat.format(16.93, "eur", Locale.US).contains("€"))
    }

    @Test fun moneyWithoutAUsableCodeIsJustTheNumber() {
        assertEquals("16.90", MoneyFormat.format(16.9, null, Locale.US))
        assertEquals("16.90", MoneyFormat.format(16.9, "???", Locale.US))
    }
}
