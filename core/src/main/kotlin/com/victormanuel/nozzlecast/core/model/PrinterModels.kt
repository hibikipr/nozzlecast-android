package com.victormanuel.nozzlecast.core.model

import java.time.Duration
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/**
 * What the printer is doing, from Bambuddy's `gcode_state` — never overridden by alerts.
 */
enum class PrinterState(val label: String) {
    PRINTING("Printing"),
    PAUSED("Paused"),
    IDLE("Idle"),
    FINISHED("Finished"),
    FAILED("Failed"),
    OFFLINE("Offline"),
}

/**
 * Bambuddy's raw job state, before [PrinterState]'s error/offline overlays collapse it.
 */
enum class JobPhase {
    PRINTING,
    PAUSED,
    IDLE,
    ;

    val isActive: Boolean
        get() = this != IDLE

    val liveNotificationLabel: String?
        get() = when (this) {
            PRINTING -> "Printing"
            PAUSED -> "Paused"
            IDLE -> null
        }
}

data class TemperatureReading(
    val current: Int,
    val target: Int? = null,
)

/**
 * The AMS that comes with a rack printer, one slot per hotend: the H3C's AMS 3H (unit 32, nine
 * slots) and the P3C's AMS 3P (unit 33, seven slots).
 */
enum class RackAMS(
    val trayBase: Int,
    val slotCount: Int,
    val displayName: String,
) {
    AMS_3H(trayBase = 28, slotCount = 9, displayName = "AMS 3H"),
    AMS_3P(trayBase = 37, slotCount = 7, displayName = "AMS 3P"),
    ;

    companion object {
        /**
         * The unit's rack kind from Bambuddy's `ams_type` (6 and 7), or from its unit id (32 and 33)
         * when Bambuddy doesn't send a type. Any other non-zero type is a regular AMS, whatever its id.
         */
        fun of(unitId: Int, amsType: Int?): RackAMS? {
            return when {
                amsType == 6 -> AMS_3H
                amsType == 7 -> AMS_3P
                amsType != null && amsType != 0 -> null
                unitId == 32 -> AMS_3H
                unitId == 33 -> AMS_3P
                else -> null
            }
        }
    }
}

/**
 * One physical filament slot: [amsIndex] identifies the AMS unit, [trayIndex] the slot within it.
 */
data class AMSTray(
    val amsIndex: Int,
    val trayIndex: Int,
    val spoolId: String? = null,
    val isLoaded: Boolean = false,
    val rawColorHex: String? = null,
    val rawMaterialLabel: String? = null,
    val amsType: Int? = null,
    val externalGlobalId: Int? = null,
) {
    val id: String
        get() = "$amsIndex-$trayIndex"

    val needsAssignment: Boolean
        get() = isLoaded && spoolId == null

    /**
     * Bambu's global id for this slot, the form `tray_now` reports the feeding slot in — the
     * same mapping as Bambuddy's `utils/tray_ids.py`.
     */
    fun globalId(isExternal: Boolean = false): Int {
        if (isExternal) return externalGlobalId ?: (254 + trayIndex)
        RackAMS.of(unitId = amsIndex, amsType = amsType)?.let { rack ->
            return rack.trayBase + trayIndex
        }
        if (amsIndex >= 128) return amsIndex
        return amsIndex * 4 + trayIndex
    }
}

data class AMSUnit(
    val index: Int,
    val trays: List<AMSTray>,
    val isHT: Boolean = false,
    val humidity: Int? = null,
    val temperature: Double? = null,
    val feedsRightNozzle: Boolean? = null,
    val isDrying: Boolean = false,
    val dryTargetTemp: Int? = null,
    val dryFilament: String? = null,
    val amsType: Int? = null,
) {
    val id: Int
        get() = index

    val rack: RackAMS?
        get() = RackAMS.of(unitId = index, amsType = amsType)

    val isRegular: Boolean
        get() = !isHT && rack == null

    fun displayName(position: Int, htCount: Int = 1): String {
        rack?.let { return it.displayName }
        if (isHT) {
            return if (htCount > 1) "AMS-HT ${position + 1}" else "AMS-HT"
        }
        return "AMS ${position + 1}"
    }

    companion object {
        fun fallbackName(rawId: Int): String =
            if (rawId >= 128) "AMS-HT" else "AMS ${rawId + 1}"
    }
}

/**
 * One tool of a multi-tool Klipper printer, with what its sensors say. A null flag means the
 * machine has no sensor for it, which is not the same as "no".
 */
data class ToolSlot(
    val id: Int,
    val nozzleDiameter: String,
    val isActive: Boolean,
    val filamentPresent: Boolean?,
    val isDocked: Boolean?,
)

data class NozzleRackSlot(
    val id: Int,
    val diameter: String,
    val maxTemp: Int,
    val isEmpty: Boolean,
    val filamentColorHex: String? = null,
)

data class NozzleInfo(
    val index: Int,
    val type: String,
    val diameter: String,
)

data class HMSError(
    val fullCode: String,
    val severity: Int,
    val description: String? = null,
) {
    enum class Tier {
        ERROR,
        WARNING,
    }

    /**
     * Ordered most to least severe, so `min()` picks the highest-severity level.
     */
    enum class Level {
        ERROR,
        WARNING,
        NOTIFICATION,
        UNKNOWN,
    }

    /**
     * Faults that stopped the task (1) or paused it (2). Notifications (3) and invalid (0) return
     * null so standing advisories never turn a printer red or badge live notifications.
     */
    val tier: Tier?
        get() = when (severity) {
            1 -> Tier.ERROR
            2 -> Tier.WARNING
            else -> null
        }

    val level: Level
        get() = when (severity) {
            1 -> Level.ERROR
            2 -> Level.WARNING
            3 -> Level.NOTIFICATION
            else -> Level.UNKNOWN
        }

    val dashedCode: String?
        get() {
            if (fullCode.length != 16 || !fullCode.all { it.isHexDigit() }) return null
            return fullCode.chunked(4).joinToString("-")
        }

    val displayCode: String
        get() = dashedCode?.let { "HMS $it" } ?: fullCode

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}

data class FanSpeeds(
    val partCooling: Int? = null,
    val auxiliary: Int? = null,
    val chamber: Int? = null,
)

data class SmartPlugInfo(
    val id: Int,
    val name: String,
    val isOn: Boolean,
    val watts: Double? = null,
)

data class MaintenanceTask(
    val id: Int,
    val name: String,
    val iconName: String,
    val wikiUrl: String? = null,
    val interval: Interval,
    val elapsed: Double,
    val remaining: Double,
    val isDue: Boolean,
    val isWarning: Boolean,
    val lastPerformedAt: Instant? = null,
) {
    sealed interface Interval {
        data class PrintHours(val hours: Double) : Interval
        data class Days(val days: Double) : Interval
    }

    val progress: Double
        get() {
            val length = when (interval) {
                is Interval.PrintHours -> interval.hours
                is Interval.Days -> interval.days
            }
            if (length <= 0.0) return 1.0
            return min(1.0, max(0.0, elapsed / length))
        }
}

/** The printer's speed profile (Bambu's "print speed" modes). */
enum class PrintSpeedLevel(val mode: Int, val percent: Int) {
    SILENT(1, 50),
    STANDARD(2, 100),
    SPORT(3, 124),
    LUDICROUS(4, 166),
    ;

    companion object {
        fun fromMode(mode: Int?): PrintSpeedLevel? = entries.firstOrNull { it.mode == mode }
    }
}

/** One selectable object on the plate, from the printer's own object list. */
data class PrintableObject(val id: Int, val name: String, val x: Double?, val y: Double?, val skipped: Boolean)

data class PrintableObjectsSnapshot(
    val objects: List<PrintableObject>,
    val total: Int,
    val skippedCount: Int,
    val isPrinting: Boolean,
    /** Plate bounds `[minX, minY, maxX, maxY]`; null means the default 256 mm plate. */
    val bboxAll: List<Double>? = null,
) {
    /**
     * Where an object sits on the plate picture, as fractions of its width and height (0 = left/top).
     * Plate Y points up, the picture's Y points down, so Y is flipped. Clamped so a pin never leaves the picture.
     */
    fun normalizedPosition(obj: PrintableObject): Pair<Double, Double>? {
        val x = obj.x ?: return null
        val y = obj.y ?: return null
        val box = bboxAll?.takeIf { it.size == 4 && it[2] > it[0] && it[3] > it[1] } ?: listOf(0.0, 0.0, 256.0, 256.0)
        val nx = (x - box[0]) / (box[2] - box[0])
        val ny = 1.0 - (y - box[1]) / (box[3] - box[1])
        return nx.coerceIn(0.08, 0.92) to ny.coerceIn(0.08, 0.92)
    }
}

data class Printer(
    val id: String,
    val name: String,
    val model: String,
    val imageAssetName: String? = null,
    val state: PrinterState,
    val jobPhase: JobPhase? = null,
    val jobFileName: String? = null,
    val progress: Double? = null,
    val etaMinutesRemaining: Int? = null,
    val estimatedFinish: Instant? = etaMinutesRemaining?.let {
        Instant.now().plus(Duration.ofMinutes(it.toLong()))
    },
    val currentLayer: Int? = null,
    val totalLayers: Int? = null,
    val stageDetail: String? = null,
    val nozzle: TemperatureReading,
    val rightNozzle: TemperatureReading? = null,
    val bed: TemperatureReading,
    val chamber: TemperatureReading? = null,
    val lightOn: Boolean,
    val amsUnits: List<AMSUnit>,
    val externalTrays: List<AMSTray> = emptyList(),
    val wifiSignalDBm: Int? = null,
    val firmwareVersion: String? = null,
    val hmsErrors: List<HMSError> = emptyList(),
    val doorOpen: Boolean = false,
    val fanSpeeds: FanSpeeds = FanSpeeds(),
    val awaitingPlateClear: Boolean = false,
    val activeTrayId: Int? = null,
    val lacksDeveloperMode: Boolean = false,
    val speedLevel: PrintSpeedLevel? = null,
    /** Whether the current job allows skipping failed objects. */
    val allowSkipParts: Boolean? = null,
    /** Number of printable objects on the current plate, when reported. */
    val printableObjectsCount: Int? = null,
    /**
     * False for a PrintBuddy printer that isn't a Bambu Lab one (Klipper, Prusa, ...), which has
     * no AMS slot refresh. Bambuddy never sets it.
     */
    val isBambuProvider: Boolean = true,
    val nozzles: List<NozzleInfo> = emptyList(),
    val nozzleRack: List<NozzleRackSlot> = emptyList(),
    /** The tools of a multi-tool Klipper printer (PrintBuddy); empty for everything else. */
    val toolSlots: List<ToolSlot> = emptyList(),
    val totalPrintHours: Double? = null,
    val maintenanceOk: Boolean? = null,
    val maintenanceTasks: List<MaintenanceTask> = emptyList(),
    val smartPlug: SmartPlugInfo? = null,
    val aiDetectionEnabled: Boolean = false,
    val aiMonitoringActive: Boolean = false,
    val aiLastError: String? = null,
) {
    val isDualNozzle: Boolean
        get() = nozzles.size > 1

    val alertLevel: HMSError.Level?
        get() = hmsErrors.minOfOrNull { it.level }

    val needsAttention: Boolean
        get() {
            if (state == PrinterState.OFFLINE) return false
            return state == PrinterState.FAILED || hmsErrors.any {
                it.level == HMSError.Level.ERROR || it.level == HMSError.Level.WARNING
            }
        }

    val etaDescription: String?
        get() {
            val rawMinutes = etaMinutesRemaining ?: return null
            val minutes = max(0, rawMinutes)
            val h = minutes / 60
            val m = minutes % 60
            return if (h > 0) "${h}h ${m}m" else "${m}m"
        }

    val statusSubtitle: String
        get() = "$model · ${state.label}"

    val allTrays: List<AMSTray>
        get() = amsUnits.flatMap { it.trays }

    fun amsUnitName(amsIndex: Int): String? {
        val unit = amsUnits.firstOrNull { it.index == amsIndex } ?: return null
        if (unit.rack != null) return unit.displayName(position = 0)
        if (unit.isHT) {
            val htUnits = amsUnits.filter { it.isHT }
            val position = htUnits.indexOfFirst { it.index == amsIndex }.coerceAtLeast(0)
            return unit.displayName(position = position, htCount = htUnits.size)
        }
        val regularUnits = amsUnits.filter { it.isRegular }
        val position = regularUnits.indexOfFirst { it.index == amsIndex }.coerceAtLeast(0)
        return unit.displayName(position = position)
    }
}
