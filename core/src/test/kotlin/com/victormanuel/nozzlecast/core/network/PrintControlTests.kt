package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.model.PrintSpeedLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PrintControlTests {
    @Test
    fun speedLevelsMapFromTheServersMode() {
        assertEquals(PrintSpeedLevel.SILENT, PrintSpeedLevel.fromMode(1))
        assertEquals(PrintSpeedLevel.LUDICROUS, PrintSpeedLevel.fromMode(4))
        assertEquals(listOf(50, 100, 124, 166), PrintSpeedLevel.entries.map { it.percent })
        assertNull(PrintSpeedLevel.fromMode(0))
        assertNull(PrintSpeedLevel.fromMode(null))
    }

    @Test
    fun statusCarriesSpeedAndSkipFields() {
        val dto = NozzleCastJson.decodeFromString<BambuddyStatusDto>(
            """{"id":1,"connected":true,"state":"RUNNING","speed_level":3,"allow_skip_parts":true,"printable_objects_count":4}""",
        )
        assertEquals(3, dto.speedLevel)
        assertEquals(true, dto.allowSkipParts)
        assertEquals(4, dto.printableObjectsCount)
    }

    @Test
    fun objectListsDecodeWithSnakeCaseCounts() {
        val dto = NozzleCastJson.decodeFromString<BambuddyPrintableObjectsResponseDto>(
            """{"objects":[{"id":1,"name":"A","x":1.5,"y":2,"skipped":false},{"id":2,"name":"B","skipped":true}],"total":2,"skipped_count":1,"is_printing":true}""",
        )
        assertEquals(2, dto.objects.size)
        assertEquals(1, dto.skippedCount)
        assertEquals(true, dto.objects[1].skipped)
    }
}
