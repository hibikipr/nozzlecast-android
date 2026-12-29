package com.victormanuel.nozzlecast.core.model

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Mirrors the iOS app's SpoolSearchTests: the search covers the same fields as Bambuddy's.
class SpoolSearchTests {
    private fun spool(
        id: String = "48",
        subtype: String? = "Galaxy",
        location: SpoolLocation = SpoolLocation.Ams("1", 0, 1),
        note: String? = null,
        suppliers: List<SpoolSupplier> = emptyList(),
    ) = Spool(
        id = id, material = "PLA", colorName = "Red", colorHex = "#FF0000", brand = "Panchroma",
        remainingPercent = 39, netWeightGrams = 1000, location = location, subtype = subtype, note = note, suppliers = suppliers,
    )

    @Test
    fun subtypeIsSearched() {
        assertTrue(spool().matchesSearch("galaxy"))
        assertFalse(spool(subtype = null).matchesSearch("galaxy"))
    }

    @Test
    fun storageLocationNoteAndSuppliersAreSearched() {
        assertTrue(spool(location = SpoolLocation.Storage("Shelf B")).matchesSearch("shelf"))
        assertTrue(spool(note = "Dried twice").matchesSearch("dried"))
        val withSupplier = spool(suppliers = listOf(SpoolSupplier("Filamentive", "A-77")))
        assertTrue(withSupplier.matchesSearch("filamen"))
        assertTrue(withSupplier.matchesSearch("a-77"))
    }

    @Test
    fun idSearchIsPartialUnlessHashPrefixed() {
        assertTrue(spool(id = "48").matchesSearch("4"))
        assertTrue(spool(id = "48").matchesSearch("#48"))
        assertFalse(spool(id = "148").matchesSearch("#48"))
        assertEquals("48", exactSpoolIdQuery(" #048 "))
        assertEquals(null, exactSpoolIdQuery("#4x"))
    }

    @Test
    fun emptyQueryMatches() {
        assertTrue(spool().matchesSearch("  "))
    }
}
