package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyLocationDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StorageLocationTests {
    private val dtos = listOf(
        BambuddyLocationDto(3, "Shelf 10", parentId = 2),
        BambuddyLocationDto(2, "Rack", parentId = 1),
        BambuddyLocationDto(1, "Garage"),
        BambuddyLocationDto(4, "Shelf 2", parentId = 2, path = "Garage / Rack / Shelf 2"),
        BambuddyLocationDto(5, "Loop A", parentId = 6),
        BambuddyLocationDto(6, "Loop B", parentId = 5),
        BambuddyLocationDto(7, "Orphan", parentId = 99),
    )

    @Test
    fun ordersTreeNaturallyAndBuildsPaths() {
        val list = StorageLocationHierarchy.build(dtos)
        assertEquals(7, list.size)
        assertEquals(listOf(1, 2, 4, 3), list.take(4).map { it.id })
        assertEquals(listOf(0, 1, 2, 2), list.take(4).map { it.depth })
        assertEquals("Garage / Rack / Shelf 10", list.first { it.id == 3 }.fullPath)
        assertEquals("Garage / Rack / Shelf 2", list.first { it.id == 4 }.fullPath)
        assertEquals(null, list.first { it.id == 7 }.parentId)
    }

    @Test
    fun filteringIncludesDescendants() {
        val list = StorageLocationHierarchy.build(dtos)
        assertEquals(setOf(2, 3, 4), StorageLocationHierarchy.descendantIds(2, list))
        fun spool(locId: Int?, name: String? = null) = testSpool(locId, name)
        assertTrue(StorageLocationHierarchy.spoolIsIn(spool(3), 1, list))
        assertFalse(StorageLocationHierarchy.spoolIsIn(spool(1), 2, list))
        assertTrue(StorageLocationHierarchy.spoolIsIn(spool(null, "Garage / Rack / Shelf 2"), 2, list))
        assertFalse(StorageLocationHierarchy.spoolIsIn(spool(null, "Garage Two"), 1, list))
    }

    private fun testSpool(locId: Int?, name: String?) = Spool(
        id = "bb-1", material = "PLA", colorName = "x", colorHex = "000000", brand = "b",
        remainingPercent = 100, netWeightGrams = 1000,
        location = SpoolLocation.Storage(name), storageLocationId = locId,
    )
}
