package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.model.QueueTodoKind
import com.victormanuel.nozzlecast.core.model.QueueTodoMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueueTodoTests {
    private val json = """
        {"count":3,"groups":[
          {"printer_id":214,"printer_name":"Sam","entries":[
            {"kind":"plate_clear","jobs":[{"id":7,"name":"Benchy.3mf","can_start":false}]},
            {"kind":"load_filament","jobs":[{"id":8,"name":"Cube"}],"detail":" PLA missing ",
             "filaments":[{"type":"PLA","color":"FF0000","color_name":"Red","short":true,"required_grams":42.5,"nozzle":0}]}]},
          {"printer_name":"Any X1C","target_model":"X1C","entries":[{"kind":"weird_thing","jobs":[]}]}
        ]}
    """.trimIndent()

    @Test
    fun decodesGroupsAndMapsPrinterIds() {
        val (groups, count) = QueueTodoMapper.mapResponse(NozzleCastJson.decodeFromString(json))
        assertEquals(3, count)
        assertEquals("bb-214", groups[0].printerId)
        assertNull(groups[1].printerId)
        assertEquals("model-X1C", groups[1].id)
        assertEquals(QueueTodoKind.PLATE_CLEAR, groups[0].entries[0].kind)
        assertEquals(false, groups[0].entries[0].jobs[0].canStart)
    }

    @Test
    fun trimsDetailAndKeepsFilamentFacts() {
        val (groups, _) = QueueTodoMapper.mapResponse(NozzleCastJson.decodeFromString(json))
        val entry = groups[0].entries[1]
        assertEquals("PLA missing", entry.detail)
        val fil = entry.filaments.single()
        assertTrue(fil.isShort)
        assertEquals(42.5, fil.requiredGrams)
        assertEquals("Red", fil.colorName)
    }

    @Test
    fun unknownKindsKeepTheirServerKey() {
        val (groups, _) = QueueTodoMapper.mapResponse(NozzleCastJson.decodeFromString(json))
        val entry = groups[1].entries.single()
        assertEquals(QueueTodoKind.OTHER, entry.kind)
        assertEquals("Weird Thing", entry.fallbackTitle)
    }
}

class HmsCodeExtractionTests {
    @Test
    fun findsSeparatedAndCompactCodesInReadingOrder() {
        val text = "Error HMS_0500-0500-0001-0007 then hms 0c00010000010001 and again 0500_0500_0001_0007"
        assertEquals(
            listOf("0500-0500-0001-0007", "0C00-0100-0001-0001"),
            HmsCodeLookup.extractCodes(text),
        )
    }

    @Test
    fun ignoresPlainNumbers() {
        assertEquals(emptyList(), HmsCodeLookup.extractCodes("Print finished at 1234-5678"))
    }
}

class TimelapseTests {
    @Test
    fun sniffsContainerFromMagicBytes() {
        val avi = "RIFF".encodeToByteArray() + byteArrayOf(0, 0, 0, 0) + "AVI ".encodeToByteArray()
        assertEquals("avi", TimelapseDownload.sniffExtension(avi))
        assertEquals("mkv", TimelapseDownload.sniffExtension(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 1)))
        assertEquals("mp4", TimelapseDownload.sniffExtension("....ftypisom".encodeToByteArray()))
        assertEquals("mp4", TimelapseDownload.sniffExtension(ByteArray(0)))
    }
}
