package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyQueueCreateBody
import com.victormanuel.nozzlecast.core.network.BambuddyRequiredFilamentDto
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReprintAmsMatcherTests {
    private fun opt(id: Int, material: String, hex: String?) =
        ReprintAmsMatcher.SlotOption(id, "slot $id", material, hex, isExternal = false)

    private fun req(slot: Int, type: String, color: String?, used: Boolean? = null) =
        BambuddyRequiredFilamentDto(slotId = slot, type = type, color = color, usedInPlate = used)

    @Test
    fun autoMapPicksClosestColourOfTheSameFamilyWithoutReuse() {
        val options = listOf(opt(0, "PLA", "FF0000"), opt(1, "PLA", "FE2020"), opt(2, "PETG", "00FF00"))
        val reqs = listOf(req(1, "PLA", "FF0000"), req(2, "PLA-CF", "FF1010"), req(3, "ABS", "000000"))
        assertEquals(mapOf(1 to 0, 2 to 1), ReprintAmsMatcher.autoMap(reqs, options))
    }

    @Test
    fun autoMapSkipsSlotsThePlateDoesNotUse() {
        val options = listOf(opt(0, "PLA", "FF0000"))
        assertEquals(emptyMap(), ReprintAmsMatcher.autoMap(listOf(req(1, "PLA", "FF0000", used = false)), options))
    }

    @Test
    fun amsMappingIsZeroIndexedWithMinusOneGaps() {
        val reqs = listOf(req(1, "PLA", null), req(2, "PLA", null), req(4, "PLA", null))
        assertEquals(listOf(5, -1, -1, 9), ReprintAmsMatcher.buildAmsMapping(reqs, mapOf(1 to 5, 4 to 9)))
        assertNull(ReprintAmsMatcher.buildAmsMapping(reqs, emptyMap()))
    }

    @Test
    fun materialFamilyComparesTheFirstWord() {
        assertTrue(ReprintAmsMatcher.sameMaterialFamily("PLA Basic", "pla-cf"))
        assertFalse(ReprintAmsMatcher.sameMaterialFamily("PETG", "PLA"))
        assertFalse(ReprintAmsMatcher.sameMaterialFamily("", "PLA"))
    }

    @Test
    fun queueBodyUsesSnakeCaseAndOmitsUnsetSources() {
        val json = NozzleCastJson.encodeToString(
            BambuddyQueueCreateBody(archiveId = 5, printerId = 2, amsMapping = listOf(1, -1), plateId = null, manualStart = true, insertAtTop = false, useAms = true),
        )
        assertTrue(json.contains("\"archive_id\":5"))
        assertTrue(json.contains("\"ams_mapping\":[1,-1]"))
        assertTrue(json.contains("\"manual_start\":true"))
        assertFalse(json.contains("library_file_id"))
    }
}
