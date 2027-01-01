package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyAssignmentDto
import com.victormanuel.nozzlecast.core.network.BambuddyMaintenanceItemDto
import com.victormanuel.nozzlecast.core.network.BambuddyMaintenanceSummaryDto
import com.victormanuel.nozzlecast.core.network.BambuddyObicoStatusDto
import com.victormanuel.nozzlecast.core.network.BambuddyToolSlotDto
import com.victormanuel.nozzlecast.core.network.BambuddyPrintLogEntryDto
import com.victormanuel.nozzlecast.core.network.BambuddyPrinterDto
import com.victormanuel.nozzlecast.core.network.BambuddyQueueItemDto
import com.victormanuel.nozzlecast.core.network.BambuddyShoppingListItemDto
import com.victormanuel.nozzlecast.core.network.BambuddySmartPlugStatusDto
import com.victormanuel.nozzlecast.core.network.BambuddySmartPlugSummaryDto
import com.victormanuel.nozzlecast.core.network.BambuddySpoolDto
import com.victormanuel.nozzlecast.core.network.BambuddySpoolUsageDto
import com.victormanuel.nozzlecast.core.network.BambuddyStatusDto
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SmartPlugPair(
    val info: BambuddySmartPlugSummaryDto,
    val status: BambuddySmartPlugStatusDto,
)

data class PrinterExtras(
    val status: BambuddyStatusDTOAlias? = null,
    val maintenance: BambuddyMaintenanceSummaryDto? = null,
    val smartPlug: SmartPlugPair? = null,
)

typealias BambuddyStatusDTOAlias = BambuddyStatusDto

object BambuddyMapper {
    private val INTERNAL_COLOR_CODE_REGEX = Regex("^[A-Z]\\d+-[A-Z]\\d+$")
    private val COMPACT_OFFSET_REGEX = Regex("""([+-]\d{2})(\d{2})$""")
    private val COLON_OFFSET_REGEX = Regex("""([+-]\d{2}:\d{2})$""")

    private val ENCLOSED_HINTS = listOf("VORON", "CORE ONE", "CENTAURI", "CREALITY K1", "CREALITY K2", "SNAPMAKER")
    private val OPEN_FRAME_HINTS = listOf("MK3", "MK4", "XL", "MINI", "ENDER", "CR-10", "NEPTUNE")

    /**
     * The model's image. Bambu models have their own art; other printers get a stylised stand-in
     * from PrintBuddy's model names (`frontend/src/utils/printerModels.ts`, free text and often
     * empty for non-Bambu printers) and provider ids (klipper, mainsail, fluidd, prusalink,
     * prusaconnect, elegoo_sdcp, octoprint). Anything unrecognised gets the generic art.
     */
    fun assetName(forModel: String, provider: String? = null): String {
        val m = forModel.uppercase(Locale.ROOT)
        val bambu = when {
            "X1C" in m || "X1 CARBON" in m -> "PrinterX1C"
            "X1E" in m -> "PrinterX1E"
            "P1S" in m -> "PrinterP1S"
            "P1P" in m -> "PrinterP1P"
            "P2S" in m -> "PrinterP2S"
            "P3C" in m -> "PrinterP3C"
            "H2C" in m -> "PrinterH2C"
            "H3C" in m -> "PrinterH3C"
            "H2S" in m -> "PrinterH2S"
            "H2D" in m -> "PrinterH2D"
            "X2D" in m -> "PrinterX2D"
            "A2L" in m -> "PrinterA2L"
            m == "A1" || m == "A1 F" || m == "A1 MINI" -> "PrinterA1"
            m == "X1" -> "PrinterX1C"
            else -> null
        }
        if (bambu != null) return bambu
        return when {
            "SL1" in m -> "PrinterGeneric" // a resin printer, not a filament one
            ENCLOSED_HINTS.any { it in m } -> "PrinterCoreXY"
            OPEN_FRAME_HINTS.any { it in m } -> "PrinterCartesian"
            "GENERIC FDM" in m -> "PrinterGeneric"
            else -> when (provider?.lowercase(Locale.ROOT)) {
                "klipper", "mainsail", "fluidd", "moonraker", "elegoo_sdcp" -> "PrinterCoreXY"
                "prusalink", "prusaconnect", "octoprint" -> "PrinterCartesian"
                else -> "PrinterGeneric"
            }
        }
    }

    /** PrintBuddy's `tool_slots` for a multi-tool Klipper machine, ordered by tool number. */
    fun mapToolSlots(dtos: List<BambuddyToolSlotDto>?): List<ToolSlot> =
        dtos.orEmpty().sortedBy { it.id }.map {
            ToolSlot(
                id = it.id,
                nozzleDiameter = it.nozzleDiameter.orEmpty(),
                isActive = it.active ?: false,
                filamentPresent = it.filamentPresent,
                isDocked = it.docked,
            )
        }

    fun mapState(dto: BambuddyStatusDto?): PrinterState {
        if (dto == null || !dto.connected) return PrinterState.OFFLINE
        return when (dto.state.uppercase(Locale.ROOT)) {
            "RUNNING", "PRINTING", "PREPARE", "SLICING" -> PrinterState.PRINTING
            "PAUSE", "PAUSED" -> PrinterState.PAUSED
            "FINISH", "FINISHED" -> PrinterState.FINISHED
            "FAILED" -> PrinterState.FAILED
            else -> PrinterState.IDLE
        }
    }

    fun mapJobPhase(dto: BambuddyStatusDto?): JobPhase? {
        if (dto == null || !dto.connected) return null
        return when (dto.state.uppercase(Locale.ROOT)) {
            "RUNNING", "PRINTING", "PREPARE", "SLICING" -> JobPhase.PRINTING
            "PAUSE", "PAUSED" -> JobPhase.PAUSED
            else -> JobPhase.IDLE
        }
    }

    fun stageDetail(stgCurName: String?, stateLabel: String): String? {
        if (stgCurName.isNullOrEmpty() || stgCurName == stateLabel) return null
        return stgCurName
    }

    fun mapPrinter(
        dto: BambuddyPrinterDto,
        extras: PrinterExtras,
        obico: BambuddyObicoStatusDto?,
        assignmentsByPrinterSlot: Map<String, BambuddyAssignmentDto>,
    ): Printer {
        val id = "bb-${dto.id}"
        val status = extras.status
        val hmsErrors = status?.hmsErrors.orEmpty().map { hms ->
            HMSError(fullCode = hms.fullCode, severity = hms.severity, description = hms.description)
        }
        val state = mapState(status)
        val temps = status?.temperatures

        fun reading(current: Double?, target: Double?): TemperatureReading =
            TemperatureReading(
                current = (current ?: 0.0).roundToInt(),
                target = if ((target ?: 0.0) > 0.0) target?.roundToInt() else null,
            )

        val chamber = temps?.chamber?.let { TemperatureReading(current = it.roundToInt(), target = null) }
        val rightNozzle = temps?.nozzle2?.let { reading(it, temps.nozzle2Target) }

        val amsSwitchInlet = status?.amsSwitchInlet.orEmpty()
        fun feedsRightNozzle(unitId: Int): Boolean? = when (amsSwitchInlet[unitId.toString()]) {
            "A" -> false
            "B" -> true
            else -> null
        }

        val amsUnits = status?.ams.orEmpty().map { unit ->
            AMSUnit(
                index = unit.id,
                trays = unit.tray.map { tray ->
                    val assignment = assignmentsByPrinterSlot["${dto.id}-${unit.id}-${tray.id}"]
                    AMSTray(
                        amsIndex = unit.id,
                        trayIndex = tray.id,
                        spoolId = assignment?.let { "bb-${it.spoolId}" },
                        isLoaded = tray.exists ?: false,
                        rawColorHex = tray.trayColor?.takeIf { it.isNotEmpty() }
                            ?.let { "#" + it.take(6).uppercase(Locale.ROOT) },
                        rawMaterialLabel = tray.trayType?.takeIf { it.isNotEmpty() },
                        amsType = unit.amsType,
                    )
                },
                isHT = unit.isAmsHt ?: false,
                humidity = unit.humidity,
                temperature = unit.temp,
                feedsRightNozzle = feedsRightNozzle(unit.id),
                isDrying = (unit.dryStatus ?: 0) != 0,
                dryTargetTemp = unit.dryTargetTemp,
                dryFilament = unit.dryFilament?.takeIf { it.isNotEmpty() },
                amsType = unit.amsType,
            )
        }

        val externalTrays = status?.vtTray.orEmpty().mapIndexed { index, tray ->
            AMSTray(
                amsIndex = -1,
                trayIndex = index,
                spoolId = null,
                isLoaded = tray.exists ?: false,
                rawColorHex = tray.trayColor?.takeIf { it.isNotEmpty() }
                    ?.let { "#" + it.take(6).uppercase(Locale.ROOT) },
                rawMaterialLabel = tray.trayType?.takeIf { it.isNotEmpty() },
                externalGlobalId = tray.id,
            )
        }

        val nozzles = status?.nozzles.orEmpty().mapIndexed { index, n ->
            NozzleInfo(index = index, type = n.nozzleType, diameter = n.nozzleDiameter)
        }

        val nozzleRack = status?.nozzleRack.orEmpty().map { slot ->
            NozzleRackSlot(
                id = slot.id,
                diameter = slot.nozzleDiameter,
                maxTemp = slot.maxTemp,
                isEmpty = slot.serialNumber.isEmpty() || slot.serialNumber == "N/A",
                filamentColorHex = slot.filamentColor.takeIf { it.isNotEmpty() }
                    ?.let { "#" + it.take(6).uppercase(Locale.ROOT) },
            )
        }

        val smartPlug = extras.smartPlug?.let { plug ->
            SmartPlugInfo(
                id = plug.info.id,
                name = plug.info.name,
                isOn = plug.status.state?.uppercase(Locale.ROOT) == "ON",
                watts = plug.status.energy?.power,
            )
        }

        val progress = status?.progress?.let { it / 100.0 }
        val remaining = status?.remainingTime?.takeIf { value ->
            RemainingTimeTrust.isTrustworthy(remainingMinutes = value.toDouble(), progress = progress)
        }
        val activeJobState = state == PrinterState.PRINTING || state == PrinterState.PAUSED
        val job = if (activeJobState) status?.subtaskName?.takeIf { it.isNotEmpty() } else null

        val maintenanceTasks = extras.maintenance?.maintenanceItems.orEmpty()
            .filter { it.enabled }
            .map(::mapMaintenanceTask)
            .sortedWith { a, b ->
                val rankA = if (a.isDue) 0 else if (a.isWarning) 1 else 2
                val rankB = if (b.isDue) 0 else if (b.isWarning) 1 else 2
                if (rankA != rankB) rankA.compareTo(rankB) else b.progress.compareTo(a.progress)
            }

        return Printer(
            id = id,
            name = dto.name,
            model = dto.model,
            imageAssetName = assetName(dto.model, dto.provider),
            state = state,
            jobPhase = mapJobPhase(status),
            jobFileName = job,
            progress = if (activeJobState) progress else null,
            etaMinutesRemaining = if (activeJobState) remaining else null,
            currentLayer = if (activeJobState) status?.layerNum else null,
            totalLayers = if (activeJobState) status?.totalLayers else null,
            stageDetail = if (activeJobState) stageDetail(status?.stgCurName, state.label) else null,
            nozzle = reading(temps?.nozzle, temps?.nozzleTarget),
            rightNozzle = rightNozzle,
            bed = reading(temps?.bed, temps?.bedTarget),
            chamber = chamber,
            lightOn = status?.chamberLight ?: false,
            amsUnits = amsUnits,
            externalTrays = externalTrays,
            wifiSignalDBm = status?.wifiSignal,
            firmwareVersion = status?.firmwareVersion,
            hmsErrors = hmsErrors,
            doorOpen = status?.doorOpen ?: false,
            fanSpeeds = FanSpeeds(
                partCooling = status?.coolingFanSpeed,
                auxiliary = status?.bigFan1Speed,
                chamber = status?.bigFan2Speed,
            ),
            awaitingPlateClear = status?.awaitingPlateClear ?: false,
            activeTrayId = if (activeJobState) status?.trayNow?.takeUnless { it == 255 } else null,
            lacksDeveloperMode = status?.developerMode == false,
            speedLevel = PrintSpeedLevel.fromMode(status?.speedLevel),
            allowSkipParts = status?.allowSkipParts,
            printableObjectsCount = status?.printableObjectsCount,
            isBambuProvider = dto.provider == null || dto.provider.equals("bambu", ignoreCase = true),
            nozzles = nozzles,
            nozzleRack = nozzleRack,
            toolSlots = mapToolSlots(status?.toolSlots),
            totalPrintHours = extras.maintenance?.totalPrintHours,
            maintenanceOk = extras.maintenance?.let { it.dueCount == 0 && it.warningCount == 0 },
            maintenanceTasks = maintenanceTasks,
            smartPlug = smartPlug,
            aiDetectionEnabled = obico?.enabled ?: false,
            aiMonitoringActive = obico?.perPrinter?.containsKey(dto.id.toString()) == true,
            aiLastError = obico?.lastError,
        )
    }

    fun rgba(hex: String, alpha: Double): String {
        val byte = (min(max(alpha, 0.0), 1.0) * 255.0).roundToInt()
        val clean = hex.replace("#", "").uppercase(Locale.ROOT)
        return clean + "%02X".format(Locale.ROOT, byte)
    }

    fun parseAlpha(rgba: String?): Double {
        if (rgba == null) return 1.0
        val clean = rgba.trim('#')
        if (clean.length < 8) return 1.0
        val alphaByte = clean.takeLast(2).toIntOrNull(16) ?: return 1.0
        return alphaByte.toDouble() / 255.0
    }

    fun parseExtraColors(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(',').mapNotNull { part ->
            val hex = part.trim().trim('#')
            if (hex.isEmpty()) null else "#" + hex.uppercase(Locale.ROOT)
        }
    }

    fun formatExtraColors(hexes: List<String>): String? {
        val cleaned = hexes.map { it.trim().trim('#').uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        return if (cleaned.isEmpty()) null else cleaned.joinToString(",")
    }

    fun resolveSpoolColorName(
        colorName: String?,
        rgba: String?,
        catalog: Map<String, String>,
        colorNameIsSynthesized: Boolean = false,
    ): String? {
        val readable = colorName?.takeIf {
            it.isNotEmpty() && !INTERNAL_COLOR_CODE_REGEX.matches(it)
        }
        if (readable != null && !colorNameIsSynthesized) return readable
        if (rgba != null) {
            val clean = rgba.trim('#').lowercase(Locale.ROOT)
            if (clean.length >= 6) {
                if (clean.length == 8 && clean.endsWith("00")) return "Clear"
                catalog[clean.substring(0, 6)]?.let { return it }
            }
        }
        return readable
    }

    fun mapSpool(
        dto: BambuddySpoolDto,
        assignment: BambuddyAssignmentDto?,
        locationNames: Map<Int, String>,
        colorCatalog: Map<String, String>,
        lowStockThreshold: Double,
        backend: InventoryBackend = InventoryBackend.BUILT_IN,
    ): Spool {
        val isLowStock = if (dto.archivedAt != null) {
            false
        } else {
            val label = (dto.labelWeight ?: 0).toDouble()
            val remaining = max(0.0, label - (dto.weightUsed ?: 0.0))
            val percent = if (label > 0.0) remaining / label * 100.0 else 0.0
            val threshold = dto.lowStockThresholdPct?.toDouble() ?: lowStockThreshold
            percent < threshold
        }

        val percentRemaining = if (dto.weightUsed != null && dto.labelWeight != null && dto.labelWeight > 0) {
            (100.0 * (1.0 - dto.weightUsed / dto.labelWeight.toDouble())).roundToInt().coerceIn(0, 100)
        } else {
            100
        }

        val location = if (assignment != null) {
            SpoolLocation.Ams(
                printerId = "bb-${assignment.printerId}",
                amsIndex = assignment.amsId,
                trayIndex = assignment.trayId,
            )
        } else {
            val storageText = dto.storageLocation?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedName = dto.locationId?.let { locationNames[it] } ?: storageText
            SpoolLocation.Storage(name = resolvedName)
        }

        val parsedArchiveTime = dto.archivedAt?.let(::parseBambuddyTimestamp)
        val archivedAt = if (dto.archivedAt != null) parsedArchiveTime ?: Instant.EPOCH else null
        val archivedDateIsKnown = backend == InventoryBackend.BUILT_IN && parsedArchiveTime != null

        return Spool(
            id = "bb-${dto.id}",
            material = dto.material,
            colorName = resolveSpoolColorName(
                colorName = dto.colorName,
                rgba = dto.rgba,
                catalog = colorCatalog,
                colorNameIsSynthesized = dto.colorNameIsSynthesized ?: false,
            ) ?: dto.material,
            colorHex = "#" + (dto.rgba?.take(6)?.uppercase(Locale.ROOT) ?: "808080"),
            colorAlpha = parseAlpha(dto.rgba),
            extraColorHexes = parseExtraColors(dto.extraColors),
            brand = dto.brand ?: "Unknown",
            remainingPercent = percentRemaining,
            netWeightGrams = dto.labelWeight ?: 1000,
            location = location,
            storageLocationId = if (assignment == null) dto.locationId else null,
            subtype = dto.subtype,
            effectType = dto.effectType,
            slicerFilamentId = dto.slicerFilament,
            nozzleTempMin = dto.nozzleTempMin,
            nozzleTempMax = dto.nozzleTempMax,
            costPerKg = dto.costPerKg,
            category = dto.category,
            note = dto.note,
            archivedAt = archivedAt,
            archivedDateIsKnown = archivedDateIsKnown,
            isLowStock = isLowStock,
            materialNumber = dto.materialNumber?.trim()?.takeIf { it.isNotEmpty() },
            suppliers = dto.suppliers.orEmpty().map {
                SpoolSupplier(
                    name = it.supplierName,
                    articleNumber = it.supplierArticleNumber,
                    pricePerKg = it.quotedPricePerKg,
                    isPurchaseSource = it.isPurchaseSource ?: false,
                )
            },
            lastUsedAt = dto.lastUsed?.let(::parseBambuddyTimestamp),
            tagUid = dto.tagUid?.takeIf { it.isNotEmpty() },
            trayUuid = dto.trayUuid?.takeIf { it.isNotEmpty() },
            usedWeightGrams = dto.weightUsed,
            coreWeightGrams = dto.coreWeight?.takeIf { backend == InventoryBackend.BUILT_IN && it >= 0 },
        )
    }

    fun mapMaintenanceTask(dto: BambuddyMaintenanceItemDto): MaintenanceTask {
        val isDays = dto.intervalType.equals("days", ignoreCase = true)
        val wikiUrl = dto.maintenanceTypeWikiUrl?.takeIf { raw ->
            val lower = raw.trim().lowercase(Locale.ROOT)
            lower.startsWith("http://") || lower.startsWith("https://")
        }
        return MaintenanceTask(
            id = dto.id,
            name = dto.maintenanceTypeName,
            iconName = dto.maintenanceTypeIcon ?: "wrench",
            wikiUrl = wikiUrl,
            interval = if (isDays) {
                MaintenanceTask.Interval.Days(dto.intervalHours)
            } else {
                MaintenanceTask.Interval.PrintHours(dto.intervalHours)
            },
            elapsed = if (isDays) (dto.daysSinceMaintenance ?: 0.0) else dto.hoursSinceMaintenance,
            remaining = if (isDays) (dto.daysUntilDue ?: 0.0) else dto.hoursUntilDue,
            isDue = dto.isDue,
            isWarning = dto.isWarning,
            lastPerformedAt = dto.lastPerformedAt?.let(::parseBambuddyTimestamp),
        )
    }

    fun printDisplayName(raw: String?): String? {
        var name = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = name.lowercase(Locale.ROOT)
        for (suffix in listOf(".gcode.3mf", ".3mf", ".gcode")) {
            if (lower.endsWith(suffix)) {
                name = name.dropLast(suffix.length)
                break
            }
        }
        return name.takeIf { it.isNotEmpty() }
    }

    /** "X1C / P1S" for a job that may run on several models (Bambuddy 1.4.1), "P1S" for one, null for none. */
    fun anyModelsLabel(primary: String?, extra: List<String>?): String? {
        val seen = mutableSetOf<String>()
        val models = (listOf(primary) + (extra ?: emptyList()))
            .mapNotNull { it?.trim() }
            .filter { it.isNotEmpty() && seen.add(it.lowercase(Locale.ROOT)) }
        return models.takeIf { it.isNotEmpty() }?.joinToString(" / ")
    }

    fun mapQueue(
        dtos: List<BambuddyQueueItemDto>,
        printerName: (String) -> String?,
    ): List<QueuedPrint> = dtos.mapNotNull { dto ->
        val status = when (dto.status.lowercase(Locale.ROOT)) {
            "pending" -> QueuedPrint.Status.PENDING
            "printing" -> QueuedPrint.Status.PRINTING
            else -> return@mapNotNull null
        }
        val printerId = dto.printerId?.let { "bb-$it" }
        val destination = printerId?.let(printerName)
            ?: dto.printerName
            ?: anyModelsLabel(dto.targetModel, dto.extraTargetModels)?.let { "Any $it" }
            ?: "Any printer"
        val thumbnail = dto.archiveId?.let { QueuedPrint.Thumbnail.Archive(it) }
            ?: dto.libraryFileId?.let { QueuedPrint.Thumbnail.LibraryFile(it) }
        QueuedPrint(
            id = "q-${dto.id}",
            bambuddyId = dto.id,
            name = printDisplayName(dto.archiveName ?: dto.libraryFileName) ?: "Print job ${dto.id}",
            printerId = printerId,
            destination = destination,
            status = status,
            position = dto.position,
            isStaged = dto.manualStart,
            scheduledAt = dto.scheduledTime?.let(::parseBambuddyTimestamp),
            waitingReason = dto.waitingReason,
            estimatedDurationSeconds = dto.printTimeSeconds?.toLong(),
            filamentGrams = dto.filamentUsedGrams,
            filamentType = dto.filamentType,
            filamentColorHex = dto.filamentColor,
            thumbnail = thumbnail,
        )
    }.sortedWith(
        compareBy<QueuedPrint> { if (it.status == QueuedPrint.Status.PRINTING) 0 else 1 }
            .thenBy { it.position },
    )

    fun mapQueueJob(dto: BambuddyQueueItemDto, printerName: (String) -> String?): QueueJob {
        fun String?.cleaned() = this?.trim()?.takeIf { it.isNotEmpty() }
        val printerId = dto.printerId?.let { "bb-$it" }
        return QueueJob(
            id = dto.id,
            name = printDisplayName(dto.archiveName ?: dto.libraryFileName) ?: "Print job ${dto.id}",
            destination = printerId?.let(printerName)
                ?: dto.printerName
                ?: anyModelsLabel(dto.targetModel, dto.extraTargetModels)?.let { "Any $it" }
                ?: "Any printer",
            status = QueueJob.Status.parse(dto.status),
            label = dto.label.cleaned(),
            createdBy = dto.createdByUsername.cleaned(),
            startedAt = dto.startedAt?.let(::parseBambuddyTimestamp),
            finishedAt = dto.completedAt?.let(::parseBambuddyTimestamp),
            errorMessage = dto.errorMessage.cleaned(),
            durationSeconds = dto.printTimeSeconds?.toLong(),
            filamentGrams = dto.filamentUsedGrams,
            filamentType = dto.filamentType,
            filamentColorHex = dto.filamentColor,
            thumbnail = dto.archiveId?.let { QueuedPrint.Thumbnail.Archive(it) }
                ?: dto.libraryFileId?.let { QueuedPrint.Thumbnail.LibraryFile(it) },
        )
    }

    fun mapPrintRecord(
        dto: BambuddyPrintLogEntryDto,
        printerName: (String) -> String?,
    ): PrintRecord {
        val printerId = dto.printerId?.let { "bb-$it" }
        return PrintRecord(
            id = "log-${dto.id}",
            logId = dto.id,
            archiveId = dto.archiveId,
            name = printDisplayName(dto.printName) ?: "Untitled print",
            printerId = printerId,
            printerName = printerId?.let(printerName) ?: dto.printerName,
            outcome = PrintRecord.Outcome.parse(dto.status),
            startedAt = dto.startedAt?.let(::parseBambuddyTimestamp),
            finishedAt = parseBambuddyTimestamp(dto.completedAt ?: dto.createdAt),
            durationSeconds = dto.durationSeconds?.toLong(),
            filamentGrams = dto.filamentUsedGrams,
            filamentType = dto.filamentType,
            filamentColorHex = dto.filamentColor,
            cost = dto.cost,
            failureReason = dto.failureReason,
            verdict = PrintVerdict.fromRaw(dto.userVerdict),
            acceptsVerdict = false,
            queueJobId = dto.queueItemId,
            hasTimelapse = dto.archiveId != null && !dto.timelapsePath.isNullOrBlank(),
            plateId = dto.plateId,
        )
    }

    fun mapShoppingListItem(dto: BambuddyShoppingListItemDto): ShoppingListItem =
        ShoppingListItem(
            id = "shop-${dto.id}",
            bambuddyId = dto.id,
            material = dto.material,
            subtype = dto.subtype,
            brand = dto.brand,
            colorName = dto.colorName,
            quantity = dto.quantitySpools,
            note = dto.note,
            status = ShoppingListItem.Status.fromRaw(dto.status),
            addedAt = dto.addedAt?.let(::parseBambuddyTimestamp),
        )

    fun mapSpoolUsage(
        dto: BambuddySpoolUsageDto,
        printerName: (String) -> String?,
    ): SpoolUsageRecord =
        SpoolUsageRecord(
            id = dto.id,
            printName = printDisplayName(dto.printName) ?: "Untitled print",
            printerName = dto.printerId?.let { printerName("bb-$it") },
            grams = dto.weightUsed,
            cost = dto.cost,
            date = parseBambuddyTimestamp(dto.createdAt),
            outcome = PrintRecord.Outcome.parse(dto.status),
        )

    fun parseBambuddyTimestamp(raw: String): Instant? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val normalized = when {
            trimmed.endsWith("Z") || COLON_OFFSET_REGEX.containsMatchIn(trimmed) -> trimmed
            COMPACT_OFFSET_REGEX.containsMatchIn(trimmed) ->
                COMPACT_OFFSET_REGEX.replace(trimmed, "$1:$2")
            else -> "${trimmed}Z"
        }
        return runCatching {
            OffsetDateTime.parse(normalized, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
        }.getOrNull() ?: runCatching {
            LocalDateTime.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .toInstant(ZoneOffset.UTC)
        }.getOrNull()
    }
}
