package com.victormanuel.nozzlecast.core.model

import java.time.Duration
import java.time.Instant

object MockData {
    const val LAB_H3C = "mock-lab-h3c"
    const val LOFT_P3C = "mock-loft-p3c"
    const val STUDIO_H2C = "mock-studio-h2c"
    const val WORKSHOP_X1C = "mock-workshop-x1c"
    const val GARAGE_A1 = "mock-garage-a1"
    const val OFFICE_P1S = "mock-office-p1s"

    const val SUNSET_ORANGE = "mock-spool-sunset-orange"
    const val ONYX_BLACK = "mock-spool-onyx-black"
    const val COBALT_BLUE = "mock-spool-cobalt-blue"
    const val AMBER_GOLD = "mock-spool-amber-gold"
    const val FOREST_GREEN = "mock-spool-forest-green"
    const val PURE_WHITE = "mock-spool-pure-white"
    const val MAGENTA_PINK = "mock-spool-magenta-pink"
    const val CHARCOAL_GREY = "mock-spool-charcoal-grey"
    const val CLEAR_PETG = "mock-spool-clear-petg"
    const val RAINBOW_SILK = "mock-spool-rainbow-silk"
    const val SPARKLE_BLACK = "mock-spool-sparkle-black"
    const val PANCHROMA_YELLOW_GLOW = "mock-spool-panchroma-yellow-glow"
    const val PANCHROMA_YELLOW_MATTE = "mock-spool-panchroma-yellow-matte"

    private data class RackSlot(
        val material: String,
        val colorName: String,
        val colorHex: String,
        val brand: String,
        val percent: Int,
    )

    private val h3cSlots = listOf(
        RackSlot("PLA", "Sunset Orange", "#E8622C", "Bambu Lab", 72),
        RackSlot("PLA", "Onyx Black", "#1A1A1A", "Bambu Lab", 45),
        RackSlot("PETG", "Cobalt Blue", "#2A5FCC", "Polymaker", 88),
        RackSlot("PLA", "Forest Green", "#2F6B3A", "Bambu Lab", 100),
        RackSlot("PLA", "Amber Gold", "#D9A426", "eSun", 64),
        null,
        RackSlot("PETG", "Pure White", "#F2F2F2", "Bambu Lab", 80),
        RackSlot("PLA", "Magenta Pink", "#C22A7A", "Overture", 18),
        RackSlot("PLA", "Sky Blue", "#5BA9E0", "Bambu Lab", 92),
    )

    private val p3cSlots = listOf(
        RackSlot("PLA", "Mandarin Orange", "#F99963", "Bambu Lab", 95),
        RackSlot("PLA", "Matte Charcoal", "#4A4A4A", "Bambu Lab", 58),
        RackSlot("PETG", "Teal", "#1FA89A", "Polymaker", 76),
        RackSlot("PLA", "Lime", "#8BC34A", "eSun", 40),
        RackSlot("PLA", "Lavender", "#9A7BD8", "Bambu Lab", 85),
        null,
        RackSlot("ABS", "Red", "#D32F2F", "Bambu Lab", 22),
    )

    private fun rackSpoolId(printerId: String, slot: Int): String = "mock-spool-$printerId-$slot"

    private fun rackSpools(printerId: String, amsIndex: Int, slots: List<RackSlot?>): List<Spool> =
        slots.mapIndexedNotNull { slot, entry ->
            entry?.let {
                Spool(
                    id = rackSpoolId(printerId, slot),
                    material = it.material,
                    colorName = it.colorName,
                    colorHex = it.colorHex,
                    brand = it.brand,
                    remainingPercent = it.percent,
                    netWeightGrams = 1000,
                    location = SpoolLocation.Ams(printerId = printerId, amsIndex = amsIndex, trayIndex = slot),
                )
            }
        }

    private fun rackUnit(printerId: String, index: Int, amsType: Int, slots: List<RackSlot?>): AMSUnit =
        AMSUnit(
            index = index,
            trays = slots.indices.map { slot ->
                AMSTray(
                    amsIndex = index,
                    trayIndex = slot,
                    spoolId = slots[slot]?.let { rackSpoolId(printerId, slot) },
                    isLoaded = slots[slot] != null,
                    amsType = amsType,
                )
            },
            amsType = amsType,
        )

    private fun amsUnit(trayIds: List<String?>): AMSUnit =
        AMSUnit(
            index = 0,
            trays = trayIds.mapIndexed { idx, spoolId ->
                AMSTray(
                    amsIndex = 0,
                    trayIndex = idx,
                    spoolId = spoolId,
                    isLoaded = spoolId != null,
                )
            },
        )

    fun makeSpools(): List<Spool> =
        rackSpools(LAB_H3C, 32, h3cSlots) +
            rackSpools(LOFT_P3C, 33, p3cSlots) +
            makeCoreSpools()

    private fun makeCoreSpools(): List<Spool> = listOf(
        Spool(SUNSET_ORANGE, "PLA", "Sunset Orange", "#E8622C", brand = "Bambu Lab", remainingPercent = 72, netWeightGrams = 1000, location = SpoolLocation.Ams(STUDIO_H2C, 0, 0)),
        Spool(ONYX_BLACK, "PLA", "Onyx Black", "#1A1A1A", brand = "Bambu Lab", remainingPercent = 45, netWeightGrams = 1000, location = SpoolLocation.Ams(STUDIO_H2C, 0, 1)),
        Spool(COBALT_BLUE, "PETG", "Cobalt Blue", "#2A5FCC", brand = "Polymaker", remainingPercent = 88, netWeightGrams = 1000, location = SpoolLocation.Ams(STUDIO_H2C, 0, 2)),
        Spool(AMBER_GOLD, "PLA", "Amber Gold", "#D9A426", brand = "eSun", remainingPercent = 30, netWeightGrams = 1000, location = SpoolLocation.Ams(GARAGE_A1, 0, 0)),
        Spool(FOREST_GREEN, "PLA", "Forest Green", "#2F6B3A", brand = "Bambu Lab", remainingPercent = 100, netWeightGrams = 1000, location = SpoolLocation.Ams(WORKSHOP_X1C, 0, 0)),
        Spool(PURE_WHITE, "ABS", "Pure White", "#F2F2F2", brand = "Bambu Lab", remainingPercent = 60, netWeightGrams = 1000, location = SpoolLocation.Ams(OFFICE_P1S, 0, 2)),
        Spool(MAGENTA_PINK, "TPU", "Magenta Pink", "#C22A7A", brand = "Overture", remainingPercent = 55, netWeightGrams = 500, location = SpoolLocation.Storage(null)),
        Spool(CHARCOAL_GREY, "PETG", "Charcoal Grey", "#4A4A4A", brand = "Polymaker", remainingPercent = 20, netWeightGrams = 1000, location = SpoolLocation.Ams(WORKSHOP_X1C, 0, 1)),
        Spool(CLEAR_PETG, "PETG", "Clear", "#D9E4E8", colorAlpha = 0.18, brand = "Bambu Lab", remainingPercent = 80, netWeightGrams = 1000, location = SpoolLocation.Storage(null), effectType = "translucent"),
        Spool(RAINBOW_SILK, "PLA", "Silk Multicolor", "#E8622C", extraColorHexes = listOf("#D9A426", "#2A5FCC", "#C22A7A"), brand = "eSun", remainingPercent = 65, netWeightGrams = 1000, location = SpoolLocation.Ams(WORKSHOP_X1C, 0, 2), subtype = "Multicolor", effectType = "multicolor"),
        Spool(SPARKLE_BLACK, "PLA", "Galaxy Black", "#141414", brand = "Polymaker", remainingPercent = 40, netWeightGrams = 1000, location = SpoolLocation.Ams(WORKSHOP_X1C, 0, 3), effectType = "sparkle"),
        Spool(PANCHROMA_YELLOW_GLOW, "PLA", "Yellow", "#F2C230", brand = "Panchroma", remainingPercent = 90, netWeightGrams = 1000, location = SpoolLocation.Storage(null), subtype = "Glow", effectType = "glow"),
        Spool(PANCHROMA_YELLOW_MATTE, "PLA", "Yellow", "#F2C230", brand = "Panchroma", remainingPercent = 75, netWeightGrams = 1000, location = SpoolLocation.Storage(null), subtype = "Matte", effectType = "matte"),
    )

    fun makePrinters(): List<Printer> = listOf(
        Printer(
            id = LAB_H3C,
            name = "Lab H3C",
            model = "H3C",
            imageAssetName = "PrinterH3C",
            state = PrinterState.PRINTING,
            jobPhase = JobPhase.PRINTING,
            jobFileName = "Twist_Vase_Tall.3mf",
            progress = 0.48,
            etaMinutesRemaining = 96,
            currentLayer = 118,
            totalLayers = 246,
            nozzle = TemperatureReading(current = 220, target = 220),
            bed = TemperatureReading(current = 60, target = 60),
            chamber = TemperatureReading(current = 36),
            lightOn = true,
            amsUnits = listOf(rackUnit(LAB_H3C, 32, 6, h3cSlots)),
            fanSpeeds = FanSpeeds(partCooling = 100, auxiliary = 40, chamber = 20),
            activeTrayId = RackAMS.AMS_3H.trayBase + 3,
        ),
        Printer(
            id = LOFT_P3C,
            name = "Loft P3C",
            model = "P3C",
            imageAssetName = "PrinterP3C",
            state = PrinterState.PRINTING,
            jobPhase = JobPhase.PRINTING,
            jobFileName = "Phone_Stand.3mf",
            progress = 0.27,
            etaMinutesRemaining = 74,
            currentLayer = 61,
            totalLayers = 224,
            nozzle = TemperatureReading(current = 215, target = 215),
            bed = TemperatureReading(current = 55, target = 55),
            chamber = TemperatureReading(current = 33),
            lightOn = true,
            amsUnits = listOf(rackUnit(LOFT_P3C, 33, 7, p3cSlots)),
            fanSpeeds = FanSpeeds(partCooling = 100, auxiliary = 30, chamber = 15),
            activeTrayId = RackAMS.AMS_3P.trayBase + 4,
        ),
        Printer(
            id = STUDIO_H2C,
            name = "Studio H2C",
            model = "H2C",
            imageAssetName = "PrinterH2C",
            state = PrinterState.PRINTING,
            jobPhase = JobPhase.PRINTING,
            jobFileName = "Honeycomb_Organizer.3mf",
            progress = 0.64,
            etaMinutesRemaining = 72,
            currentLayer = 140,
            totalLayers = 226,
            nozzle = TemperatureReading(current = 220, target = 220),
            rightNozzle = TemperatureReading(current = 150),
            bed = TemperatureReading(current = 60, target = 60),
            chamber = TemperatureReading(current = 38),
            lightOn = true,
            amsUnits = listOf(amsUnit(listOf(SUNSET_ORANGE, ONYX_BLACK, COBALT_BLUE, null))),
            nozzles = listOf(NozzleInfo(0, "Hardened Steel", "0.4"), NozzleInfo(1, "Hardened Steel", "0.4")),
            fanSpeeds = FanSpeeds(partCooling = 100, auxiliary = 40, chamber = 20),
            activeTrayId = 0,
        ),
        Printer(
            id = WORKSHOP_X1C,
            name = "Workshop X1C",
            model = "X1 Carbon",
            imageAssetName = "PrinterX1C",
            state = PrinterState.PRINTING,
            jobPhase = JobPhase.PRINTING,
            jobFileName = "Gridfinity_Bin_2x3.3mf",
            progress = 0.22,
            etaMinutesRemaining = 108,
            currentLayer = 56,
            totalLayers = 248,
            nozzle = TemperatureReading(current = 220, target = 220),
            bed = TemperatureReading(current = 55, target = 55),
            chamber = TemperatureReading(current = 34),
            lightOn = true,
            amsUnits = listOf(amsUnit(listOf(FOREST_GREEN, CHARCOAL_GREY, RAINBOW_SILK, SPARKLE_BLACK))),
            fanSpeeds = FanSpeeds(partCooling = 100, auxiliary = 30, chamber = 10),
            activeTrayId = 0,
            aiDetectionEnabled = true,
            aiMonitoringActive = true,
        ),
        Printer(
            id = GARAGE_A1,
            name = "Garage A1",
            model = "A1",
            imageAssetName = "PrinterA1",
            state = PrinterState.IDLE,
            jobPhase = JobPhase.IDLE,
            nozzle = TemperatureReading(current = 25),
            bed = TemperatureReading(current = 24),
            lightOn = false,
            amsUnits = listOf(amsUnit(listOf(AMBER_GOLD, null, null, null))),
        ),
        Printer(
            id = OFFICE_P1S,
            name = "Office P1S",
            model = "P1S",
            imageAssetName = "PrinterP1S",
            state = PrinterState.PAUSED,
            jobPhase = JobPhase.PAUSED,
            jobFileName = "Vase_Mode_Twist.3mf",
            progress = 0.31,
            etaMinutesRemaining = 145,
            nozzle = TemperatureReading(current = 220, target = 230),
            bed = TemperatureReading(current = 55, target = 55),
            chamber = TemperatureReading(current = 38),
            lightOn = true,
            amsUnits = listOf(amsUnit(listOf(null, null, PURE_WHITE, null))),
            hmsErrors = listOf(
                HMSError(
                    fullCode = "0500060000020005",
                    severity = 2,
                    description = "Filament runout or tangle detected on AMS slot 3.",
                ),
            ),
        ),
    )

    fun makeQueue(): List<QueuedPrint> = listOf(
        QueuedPrint("mock-q-1", 1, "Cable Clips x12", OFFICE_P1S, "Office P1S", QueuedPrint.Status.PENDING, 1, isStaged = false, waitingReason = "Waiting for the printer to finish", estimatedDurationSeconds = 2 * 3600 + 40 * 60L, filamentGrams = 38.0, filamentType = "PETG", filamentColorHex = "#1F2A44"),
        QueuedPrint("mock-q-2", 2, "Headphone Stand", GARAGE_A1, "Garage A1", QueuedPrint.Status.PENDING, 2, isStaged = true, estimatedDurationSeconds = 5 * 3600 + 10 * 60L, filamentGrams = 142.0, filamentType = "PLA", filamentColorHex = "#E2E2E2"),
        QueuedPrint("mock-q-3", 3, "Planter Insert", null, "Any X1C", QueuedPrint.Status.PENDING, 3, isStaged = false, estimatedDurationSeconds = 3 * 3600L, filamentGrams = 96.0, filamentType = "PLA", filamentColorHex = "#2E7D32"),
    )

    fun makePrintHistory(now: Instant = Instant.now()): List<PrintRecord> {
        fun record(
            n: Int,
            name: String,
            printerId: String,
            printerName: String,
            hoursAgo: Long,
            minutes: Long,
            grams: Double,
            type: String,
            color: String,
            outcome: PrintRecord.Outcome = PrintRecord.Outcome.Completed,
            archiveId: Int,
            verdict: PrintVerdict? = null,
            failureReason: String? = null,
        ): PrintRecord {
            val finishedAt = now.minus(Duration.ofHours(hoursAgo))
            val startedAt = finishedAt.minus(Duration.ofMinutes(minutes))
            return PrintRecord(
                id = "mock-log-$n",
                logId = n,
                archiveId = archiveId,
                name = name,
                printerId = printerId,
                printerName = printerName,
                outcome = outcome,
                startedAt = startedAt,
                finishedAt = finishedAt,
                durationSeconds = minutes * 60L,
                filamentGrams = grams,
                filamentType = type,
                filamentColorHex = color,
                cost = grams * 0.025,
                failureReason = failureReason,
                verdict = verdict,
            )
        }

        return listOf(
            record(7, "Phone Stand", OFFICE_P1S, "Office P1S", 2, 95, 41.0, "PLA", "#FF6B35", archiveId = 16),
            record(6, "Gridfinity Bin 2x3", WORKSHOP_X1C, "Workshop X1C", 6, 140, 64.0, "PLA", "#2F6B3A", archiveId = 15, verdict = PrintVerdict.GOOD),
            record(5, "Planter Insert", STUDIO_H2C, "Studio H2C", 12, 180, 96.0, "PLA", "#2E7D32", archiveId = 17, verdict = PrintVerdict.GOOD),
            record(4, "Vase Mode Lamp Shade", GARAGE_A1, "Garage A1", 20, 210, 88.0, "PLA", "#D9A426", outcome = PrintRecord.Outcome.Failed, archiveId = 14, failureReason = "Spaghetti detected"),
            record(3, "Gridfinity Bin 2x3", WORKSHOP_X1C, "Workshop X1C", 30, 138, 64.0, "PLA", "#2F6B3A", archiveId = 15, verdict = PrintVerdict.REJECT),
            record(2, "Cable Clips x12", OFFICE_P1S, "Office P1S", 52, 160, 38.0, "PETG", "#1F2A44", archiveId = 12, verdict = PrintVerdict.GOOD),
            record(1, "Calibration Cube", GARAGE_A1, "Garage A1", 70, 22, 9.0, "PLA", "#4F7FE0", outcome = PrintRecord.Outcome.Cancelled, archiveId = 11),
        )
    }
}
