package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.PrintRecord
import com.victormanuel.nozzlecast.core.model.QueueJob
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyDryingPlanDto
import com.victormanuel.nozzlecast.core.network.BambuddyPrintLogPageDto
import com.victormanuel.nozzlecast.core.network.BambuddyQueueItemDto
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.QueueStartFilamentHoldException
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Bambuddy130Tests {
    @Test
    fun `parses unmatched filament hold from 409 body`() {
        val body = """{"detail":{"code":"unmatched_filament","missing":["PLA #A4AAAC","PETG Black"]}}"""
        val hold = QueueStartFilamentHoldException.parse(body)
        assertNotNull(hold)
        assertEquals(QueueStartFilamentHoldException.Kind.NOT_LOADED, hold.kind)
        assertEquals(listOf("PLA #A4AAAC", "PETG Black"), hold.problems)
    }

    @Test
    fun `parses insufficient filament hold from 409 body`() {
        val body = """{"detail":{"code":"insufficient_filament","deficit":[{"slot_id":2,"ams_id":0,"tray_id":1,"filament_type":"PETG","required_grams":120.4,"remaining_grams":39.6}]}}"""
        val hold = QueueStartFilamentHoldException.parse(body)
        assertNotNull(hold)
        assertEquals(QueueStartFilamentHoldException.Kind.TOO_SHORT, hold.kind)
        assertEquals(1, hold.problems.size)
        assertTrue(hold.problems[0].contains("PETG"))
        assertTrue(hold.problems[0].contains("120"))
        assertTrue(hold.problems[0].contains("40"))
    }

    @Test
    fun `ignores other 409 conflicts`() {
        assertNull(QueueStartFilamentHoldException.parse("""{"detail":"Can only start pending items"}"""))
        assertNull(QueueStartFilamentHoldException.parse("""{"detail":{"code":"budget_exceeded"}}"""))
        assertNull(QueueStartFilamentHoldException.parse("not json"))
    }

    @Test
    fun `drying errors show the server detail text`() {
        assertEquals("AMS is busy", BambuddyApiClient.serverDetail("""{"detail":"AMS is busy"}"""))
        assertNull(BambuddyApiClient.serverDetail("""{"detail":{"code":"x"}}"""))
        assertNull(BambuddyApiClient.serverDetail("""{"detail":""}"""))
        assertNull(BambuddyApiClient.serverDetail("Bad Gateway"))
    }

    @Test
    fun `drying plan tolerates missing fields`() {
        val full = NozzleCastJson.decodeFromString<BambuddyDryingPlanDto>("""{"dryer":"ams_2_pro","printing":false,"temp":55,"hours":8,"filament":"PLA"}""")
        assertEquals(55, full.temp)
        assertEquals(8, full.hours)
        assertEquals("PLA", full.filament)
        assertNull(NozzleCastJson.decodeFromString<BambuddyDryingPlanDto>("{}").temp)
    }

    private fun record(
        log: Int,
        archive: Int?,
        outcome: PrintRecord.Outcome = PrintRecord.Outcome.Completed,
    ) = PrintRecord(
        id = "log-$log",
        logId = log,
        archiveId = archive,
        name = "Clip",
        outcome = outcome,
        finishedAt = Instant.now(),
    )

    private val sampleHistory = listOf(
        record(5, archive = 7),
        record(4, archive = 7),
        record(3, archive = 8, PrintRecord.Outcome.Failed),
        record(2, archive = 8),
        record(1, archive = null),
    )

    @Test
    fun `before Bambuddy 130 only latest completed print per archive accepts verdict`() {
        val marked = PrintRecord.markingVerdictEligibility(sampleHistory, eachPrint = false)
        assertEquals(listOf(true, false, false, false, false), marked.map { it.acceptsVerdict })
    }

    @Test
    fun `from Bambuddy 130 every completed print with archive accepts verdict`() {
        val marked = PrintRecord.markingVerdictEligibility(sampleHistory, eachPrint = true)
        assertEquals(listOf(true, true, false, true, false), marked.map { it.acceptsVerdict })
    }

    @Test
    fun `print log page detects whether Bambuddy rates each print`() {
        val newPage = NozzleCastJson.decodeFromString<BambuddyPrintLogPageDto>(
            """{"items":[],"total":0,"deleted_archive_ids":[]}""",
        )
        val oldPage = NozzleCastJson.decodeFromString<BambuddyPrintLogPageDto>(
            """{"items":[],"total":0}""",
        )
        assertTrue(newPage.ratesEachPrint)
        assertFalse(oldPage.ratesEachPrint)
    }
}

class PrintLogQueueJobTests {
    private fun page(extra: String) =
        NozzleCastJson.decodeFromString<BambuddyPrintLogPageDto>(
            """{"items":[{"id":9,"status":"completed","created_at":"2026-12-23T00:00:00"$extra}],"total":1}""",
        )

    @Test
    fun `reads queue_item_id from a 1_4_1 print log row`() {
        assertEquals(42, page(""","queue_item_id":42""").items.single().queueItemId)
    }

    @Test
    fun `absent or null queue_item_id means not queued`() {
        assertNull(page("").items.single().queueItemId)
        assertNull(page(""","queue_item_id":null""").items.single().queueItemId)
    }
}

class QueueJobMappingTests {
    private fun dto(json: String) = NozzleCastJson.decodeFromString<BambuddyQueueItemDto>(json)

    @Test
    fun `maps a failed job with its error and who queued it`() {
        val job = BambuddyMapper.mapQueueJob(
            dto("""{"id":7,"printer_id":2,"printer_name":"H2C","archive_name":"Clip.gcode.3mf","position":0,"status":"failed","manual_start":false,"label":" Order 12 ","error_message":"Filament runout","started_at":"2026-12-20T10:00:00","completed_at":"2026-12-20T11:00:00","created_by_username":"victor"}"""),
        ) { null }
        assertEquals(QueueJob.Status.Failed, job.status)
        assertEquals("H2C", job.destination)
        assertEquals("Order 12", job.label)
        assertEquals("Filament runout", job.errorMessage)
        assertEquals("victor", job.createdBy)
        assertNotNull(job.startedAt)
        assertNotNull(job.finishedAt)
    }

    @Test
    fun `maps skipped and model targeted jobs and tolerates odd statuses`() {
        val job = BambuddyMapper.mapQueueJob(
            dto("""{"id":8,"target_model":"X1C","position":1,"status":"skipped","manual_start":false}"""),
        ) { null }
        assertEquals(QueueJob.Status.Skipped, job.status)
        assertTrue(job.destination.contains("X1C"))
        assertEquals(QueueJob.Status.Cancelled, QueueJob.Status.parse("Canceled"))
        assertEquals(QueueJob.Status.Other("weird"), QueueJob.Status.parse("weird"))
    }
}
