package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.JobPhase
import com.victormanuel.nozzlecast.core.model.PrintRecord
import com.victormanuel.nozzlecast.core.model.PrintVerdict
import com.victormanuel.nozzlecast.core.model.PrinterExtras
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.QueuedPrint
import com.victormanuel.nozzlecast.core.model.ShoppingListItem
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import com.victormanuel.nozzlecast.core.network.BambuddyAmsUnitDto
import com.victormanuel.nozzlecast.core.network.BambuddyAssignmentDto
import com.victormanuel.nozzlecast.core.network.BambuddyHmsErrorDto
import com.victormanuel.nozzlecast.core.network.BambuddyMaintenanceItemDto
import com.victormanuel.nozzlecast.core.network.BambuddyMaintenanceSummaryDto
import com.victormanuel.nozzlecast.core.network.BambuddyObicoStatusDto
import com.victormanuel.nozzlecast.core.network.BambuddyPrintLogEntryDto
import com.victormanuel.nozzlecast.core.network.BambuddyPrinterDto
import com.victormanuel.nozzlecast.core.network.BambuddyQueueItemDto
import com.victormanuel.nozzlecast.core.network.BambuddyShoppingListItemDto
import com.victormanuel.nozzlecast.core.network.BambuddySpoolDto
import com.victormanuel.nozzlecast.core.network.BambuddySpoolUsageDto
import com.victormanuel.nozzlecast.core.network.BambuddyStatusDto
import com.victormanuel.nozzlecast.core.network.BambuddyTemperaturesDto
import com.victormanuel.nozzlecast.core.network.BambuddyTrayDto
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BambuddyMapperTests {
    @Test
    fun `mapState and mapJobPhase match Bambuddy rules`() {
        fun status(connected: Boolean, state: String) = BambuddyStatusDto(
            id = 1,
            name = "P1S",
            connected = connected,
            state = state,
        )

        assertEquals(PrinterState.OFFLINE, BambuddyMapper.mapState(null))
        assertEquals(PrinterState.OFFLINE, BambuddyMapper.mapState(status(false, "RUNNING")))
        assertEquals(PrinterState.PRINTING, BambuddyMapper.mapState(status(true, "PREPARE")))
        assertEquals(PrinterState.PAUSED, BambuddyMapper.mapState(status(true, "PAUSE")))
        assertEquals(PrinterState.FINISHED, BambuddyMapper.mapState(status(true, "FINISH")))
        assertEquals(PrinterState.FAILED, BambuddyMapper.mapState(status(true, "FAILED")))
        assertEquals(PrinterState.IDLE, BambuddyMapper.mapState(status(true, "IDLE")))

        assertNull(BambuddyMapper.mapJobPhase(null))
        assertNull(BambuddyMapper.mapJobPhase(status(false, "RUNNING")))
        assertEquals(JobPhase.PRINTING, BambuddyMapper.mapJobPhase(status(true, "SLICING")))
        assertEquals(JobPhase.PAUSED, BambuddyMapper.mapJobPhase(status(true, "PAUSED")))
        assertEquals(JobPhase.IDLE, BambuddyMapper.mapJobPhase(status(true, "FAILED")))
    }

    @Test
    fun `stageDetail suppresses state label echo`() {
        assertNull(BambuddyMapper.stageDetail("Printing", "Printing"))
        assertNull(BambuddyMapper.stageDetail("", "Printing"))
        assertEquals("Purifying the chamber air", BambuddyMapper.stageDetail("Purifying the chamber air", "Printing"))
    }

    @Test
    fun `mapPrinter handles dual nozzle, untrusted ETA, trayNow 255, developerMode, and Obico`() {
        val printerDto = BambuddyPrinterDto(id = 4, name = "Studio H2C", model = "H2C")
        val statusDto = BambuddyStatusDto(
            id = 4,
            name = "Studio H2C",
            connected = true,
            state = "RUNNING",
            subtaskName = "Benchy.3mf",
            progress = 10.0,
            remainingTime = 0, // Untrusted at 10% progress -> should become null
            layerNum = 12,
            totalLayers = 120,
            temperatures = BambuddyTemperaturesDto(
                bed = 60.2,
                bedTarget = 60.0,
                nozzle = 220.4,
                nozzleTarget = 220.0,
                nozzle2 = 150.1,
                nozzle2Target = 0.0,
                chamber = 38.6,
            ),
            ams = listOf(
                BambuddyAmsUnitDto(
                    id = 0,
                    tray = listOf(
                        BambuddyTrayDto(id = 0, trayColor = "E8622CFF", trayType = "PLA", exists = true),
                    ),
                ),
            ),
            developerMode = false,
            hmsErrors = listOf(BambuddyHmsErrorDto(severity = 3, fullCode = "0501040000030002")),
            amsSwitchInlet = mapOf("0" to "B"),
            trayNow = 255, // None feeding -> should map to null
            stgCurName = "Heating chamber",
        )
        val maintenance = BambuddyMaintenanceSummaryDto(
            totalPrintHours = 120.5,
            dueCount = 1,
            warningCount = 0,
            maintenanceItems = listOf(
                BambuddyMaintenanceItemDto(
                    id = 1,
                    maintenanceTypeName = "Clean nozzle",
                    enabled = true,
                    intervalHours = 100.0,
                    intervalType = "hours",
                    hoursSinceMaintenance = 20.0,
                    hoursUntilDue = 80.0,
                    isDue = false,
                    isWarning = false,
                ),
                BambuddyMaintenanceItemDto(
                    id = 2,
                    maintenanceTypeName = "Lubricate rails",
                    enabled = true,
                    intervalHours = 30.0,
                    intervalType = "days",
                    hoursSinceMaintenance = 0.0,
                    hoursUntilDue = 0.0,
                    daysSinceMaintenance = 31.0,
                    daysUntilDue = -1.0,
                    isDue = true,
                    isWarning = false,
                ),
            ),
        )
        val obico = BambuddyObicoStatusDto(
            enabled = true,
            perPrinter = mapOf("4" to JsonObject(emptyMap())),
            lastError = "Check camera",
        )
        val assignment = BambuddyAssignmentDto(id = 9, spoolId = 42, printerId = 4, amsId = 0, trayId = 0)

        val mapped = BambuddyMapper.mapPrinter(
            dto = printerDto,
            extras = PrinterExtras(status = statusDto, maintenance = maintenance),
            obico = obico,
            assignmentsByPrinterSlot = mapOf("4-0-0" to assignment),
        )

        assertEquals("bb-4", mapped.id)
        assertEquals("PrinterH2C", mapped.imageAssetName)
        assertNull(mapped.etaMinutesRemaining)
        assertNull(mapped.activeTrayId)
        assertTrue(mapped.lacksDeveloperMode)
        assertEquals("Heating chamber", mapped.stageDetail)
        assertEquals(150, mapped.rightNozzle?.current)
        assertNull(mapped.rightNozzle?.target)
        assertEquals(true, mapped.amsUnits[0].feedsRightNozzle)
        assertEquals("bb-42", mapped.amsUnits[0].trays[0].spoolId)
        assertTrue(mapped.aiDetectionEnabled)
        assertTrue(mapped.aiMonitoringActive)
        assertEquals("Check camera", mapped.aiLastError)
        assertFalse(mapped.needsAttention) // severity 3 advisory does not trigger attention
        assertEquals("Lubricate rails", mapped.maintenanceTasks.first().name) // due task sorted first
    }

    @Test
    fun `resolveSpoolColorName and mapSpool follow Bambuddy catalog and Spoolman rules`() {
        val catalog = mapOf("0086d6" to "Cyan")

        // Internal Bambu code falls back to hex catalog
        assertEquals("Cyan", BambuddyMapper.resolveSpoolColorName("A06-D0", "0086D6FF", catalog))
        // Transparent alpha 00 resolves to Clear
        assertEquals("Clear", BambuddyMapper.resolveSpoolColorName(null, "D9E4E800", catalog))
        // Synthesized Spoolman name demoted behind catalog
        assertEquals(
            "Cyan",
            BambuddyMapper.resolveSpoolColorName(
                colorName = "PLA Basic Cyan",
                rgba = "0086D6FF",
                catalog = catalog,
                colorNameIsSynthesized = true,
            ),
        )

        val dto = BambuddySpoolDto(
            id = 12,
            material = "PETG",
            colorName = "A06-D0",
            rgba = "0086D6FF",
            labelWeight = 1000,
            weightUsed = 850.0,
            locationId = 3,
            archivedAt = "2026-09-01T12:34:56.123456",
        )
        val mappedSpoolman = BambuddyMapper.mapSpool(
            dto = dto,
            assignment = null,
            locationNames = mapOf(3 to "Dry Box"),
            colorCatalog = catalog,
            lowStockThreshold = 20.0,
            backend = InventoryBackend.SPOOLMAN,
        )
        assertEquals("Cyan", mappedSpoolman.colorName)
        assertEquals(15, mappedSpoolman.remainingPercent)
        assertTrue(mappedSpoolman.isArchived)
        assertFalse(mappedSpoolman.archivedDateIsKnown)
        assertFalse(mappedSpoolman.isLowStock) // archived spools aren't low stock
        assertEquals(SpoolLocation.Storage("Dry Box"), mappedSpoolman.location)
    }

    @Test
    fun `HmsCodeLookup extracts and cleans Bambu wiki title and caches 404`() = runTest {
        var calls = 0
        val lookup = HmsCodeLookup(
            HttpClient(
                MockEngine { request ->
                    calls++
                    when {
                        request.url.encodedPath.endsWith("0500_0500_0001_0007") -> respond(
                            "<html><head><title>HMS_0500-0500-0001-0007: MQTT Command verification failed &amp; blocked | Bambu Lab Wiki</title></head></html>",
                            HttpStatusCode.OK,
                        )

                        else -> respond("Not Found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )

        val desc = lookup.description("0500-0500-0001-0007")
        assertEquals("MQTT Command verification failed & blocked", desc)
        // Cached on second read
        assertEquals(desc, lookup.description("0500-0500-0001-0007"))
        assertEquals(1, calls)

        assertNull(lookup.description("0500-0000-0000-0000"))
        assertNull(lookup.description("0500-0000-0000-0000"))
        assertEquals(2, calls)

        assertNull(HmsCodeLookup.stripWikiTitleChrome("HMS_0500_0500_0001_0007 | Bambu Lab Wiki", "0500-0500-0001-0007"))
        assertNotNull(BambuddyMapper.parseBambuddyTimestamp("2026-10-01T08:15:30.123456+0200"))
        assertEquals("Benchy", BambuddyMapper.printDisplayName("Benchy.gcode.3mf"))
    }

    @Test
    fun `mapQueue, mapPrintRecord, mapShoppingListItem, and mapSpoolUsage work as expected`() {
        val queue = BambuddyMapper.mapQueue(
            listOf(
                BambuddyQueueItemDto(id = 1, targetModel = "P1S", archiveId = 10, archiveName = "A.gcode.3mf", position = 2, status = "pending", manualStart = true),
                BambuddyQueueItemDto(id = 2, printerId = 1, libraryFileId = 5, libraryFileName = "B.3mf", position = 1, status = "printing", manualStart = false),
                BambuddyQueueItemDto(id = 3, position = 0, status = "completed", manualStart = false),
            ),
        ) { id -> if (id == "bb-1") "Office P1S" else null }

        assertEquals(2, queue.size)
        assertEquals(QueuedPrint.Status.PRINTING, queue[0].status)
        assertEquals("Office P1S", queue[0].destination)
        assertEquals(QueuedPrint.Thumbnail.LibraryFile(5), queue[0].thumbnail)
        assertEquals("Any P1S", queue[1].destination)
        assertEquals("A", queue[1].name)

        val log = BambuddyMapper.mapPrintRecord(
            BambuddyPrintLogEntryDto(
                id = 55,
                archiveId = 7,
                printName = "Hook.3mf",
                printerId = 1,
                status = "completed",
                userVerdict = "good",
                createdAt = "2026-10-01T10:00:00Z",
            ),
        ) { "Office P1S" }
        assertEquals("Hook", log.name)
        assertEquals(PrintVerdict.GOOD, log.verdict)
        assertEquals(PrintRecord.Outcome.Completed, log.outcome)

        val shop = BambuddyMapper.mapShoppingListItem(
            BambuddyShoppingListItemDto(id = 9, material = "PLA", quantitySpools = 2, status = "purchased"),
        )
        assertEquals(ShoppingListItem.Status.PURCHASED, shop.status)
        assertEquals(2, shop.quantity)

        val usage = BambuddyMapper.mapSpoolUsage(
            BambuddySpoolUsageDto(id = 3, printerId = 1, printName = "Box.3mf", weightUsed = 42.5, status = "completed", createdAt = "2026-10-01T10:00:00Z"),
        ) { "Office P1S" }
        assertEquals("Box", usage.printName)
        assertEquals("Office P1S", usage.printerName)
        assertEquals(42.5, usage.grams)
    }

    @Test
    fun `multi-model queue jobs list every model once`() {
        assertEquals("X1C / P1S / P1P", BambuddyMapper.anyModelsLabel("X1C", listOf("P1S", "P1P")))
        assertEquals("P1S", BambuddyMapper.anyModelsLabel("P1S", null))
        assertEquals("P1S", BambuddyMapper.anyModelsLabel("P1S", listOf("p1s", " ")))
        assertNull(BambuddyMapper.anyModelsLabel(null, null))

        val queue = BambuddyMapper.mapQueue(
            listOf(BambuddyQueueItemDto(id = 1, targetModel = "X1C", extraTargetModels = listOf("P1S"), position = 1, status = "pending", manualStart = false)),
        ) { null }
        assertEquals("Any X1C / P1S", queue.single().destination)
    }
}
