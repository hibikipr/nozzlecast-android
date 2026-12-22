package com.victormanuel.nozzlecast.core.niimbot

// Ported from niimbluelib by MultiMote (MIT License), https://github.com/MultiMote/niimbluelib
// src/packets/commands.ts, src/packets/enumerations.ts, src/packets/packet_generator.ts,
// src/utils/utils.ts (countPixelsForBitmapPacket, u16ToBytes) and
// src/utils/image_encoder.ts (indexPixels). Kotlin port of the iOS app's NiimbotProtocol.swift.

/** Request command ids (client -> printer), RequestCommandId in the reference. */
object NiimbotCommand {
    /** The whole frame is prefixed with 0x03 on the wire. */
    const val CONNECT = 0xC1
    const val CANCEL_PRINT = 0xDA
    const val HEARTBEAT = 0xDC
    const val PAGE_END = 0xE3
    const val PAGE_START = 0x03
    const val PRINT_BITMAP_ROW = 0x85

    /** Sent when the row has <= 6 black pixels. */
    const val PRINT_BITMAP_ROW_INDEXED = 0x83
    const val PRINT_CLEAR = 0x20
    const val PRINT_EMPTY_ROW = 0x84
    const val PRINT_END = 0xF3
    const val PRINTER_INFO = 0x40
    const val PRINTER_STATUS_DATA = 0xA5
    const val PRINT_QUANTITY = 0x15
    const val PRINT_START = 0x01
    const val PRINT_STATUS = 0xA3
    const val SET_DENSITY = 0x21
    const val SET_LABEL_TYPE = 0x23
    const val SET_PAGE_SIZE = 0x13
    const val PRINTER_CHECK_LINE = 0x86
}

/** Response command ids (printer -> client), ResponseCommandId in the reference. */
object NiimbotResponse {
    const val NOT_SUPPORTED = 0x00
    const val CONNECT = 0xC2
    const val CANCEL_PRINT = 0xD0
    const val HEARTBEAT_ADVANCED_1 = 0xDD
    const val HEARTBEAT_BASIC = 0xDE
    const val HEARTBEAT_PRINTER_INFO = 0xDF
    const val HEARTBEAT_ADVANCED_2 = 0xD9
    const val PAGE_START = 0x04
    const val PRINT_CLEAR = 0x30

    /** Sent by some printers after PageEnd, alongside the PageEnd reply. */
    const val PRINTER_CHECK_LINE = 0xD3
    const val PRINT_END = 0xF4
    const val PRINTER_STATUS_DATA = 0xB5
    const val PRINT_STATUS = 0xB3

    /** Asynchronous error report; data is one [NiimbotPrinterErrorCode] byte. */
    const val PRINT_ERROR = 0xDB
    const val PRINT_QUANTITY = 0x16
    const val PRINT_START = 0x02
    const val SET_DENSITY = 0x31
    const val SET_LABEL_TYPE = 0x33
    const val SET_PAGE_SIZE = 0x14
    const val PAGE_END = 0xE4

    /** Spontaneous page counter some printers push while printing. */
    const val PRINTER_PAGE_INDEX = 0xE0

    /** Sent before In_PrinterCheckLine. */
    const val RESET_TIMEOUT = 0xC6
    const val PRINTER_INFO_BATTERY = 0x4A
    const val PRINTER_INFO_HARDWARE = 0x4C
    const val PRINTER_INFO_SOFTWARE = 0x49
}

/** commandsMap from the reference, trimmed to the requests this app sends. */
object NiimbotCommandMap {
    /** Accepted response ids for [command], or null when the request is one-way (row data) or unknown. */
    fun expectedResponses(command: Int): List<Int>? = when (command) {
        0x85, 0x83, 0x84, 0x8A, 0x8D -> null // bitmap / indexed / empty / double colour / gray rows
        0xC1 -> listOf(0xC2) // Connect
        0xDA -> listOf(0xD0) // CancelPrint
        0xDC -> listOf(0xDE, 0xDF, 0xDD, 0xD9) // Heartbeat
        0xE3 -> listOf(0xE4) // PageEnd
        0x03 -> listOf(0x04) // PageStart
        0x20 -> listOf(0x30) // PrintClear
        0xF3 -> listOf(0xF4) // PrintEnd
        0x40 -> listOf(0x4F, 0x47, 0x4D, 0x4A, 0x41, 0x4C, 0x43, 0x46, 0x48, 0x4B, 0x49, 0x42, 0x4E) // PrinterInfo
        0xA5 -> listOf(0xB5) // PrinterStatusData
        0x15 -> listOf(0x16) // PrintQuantity
        0x01 -> listOf(0x02) // PrintStart
        0xA3 -> listOf(0xB3) // PrintStatus
        0x21 -> listOf(0x31) // SetDensity
        0x23 -> listOf(0x33) // SetLabelType
        0x13 -> listOf(0x14) // SetPageSize
        0x86 -> listOf(0xD3) // PrinterCheckLine
        else -> null
    }
}

/** Sent with SetLabelType (LabelType in the reference). */
enum class NiimbotLabelType(val value: Int) {
    INVALID(0),

    /** Default for most label printers. */
    WITH_GAPS(1),
    BLACK(2),
    CONTINUOUS(3),
    PERFORATED(4),
    TRANSPARENT(5),
    PVC_TAG(6),
    BLACK_MARK_GAP(10),
    HEAT_SHRINK_TUBE(11),
}

/** Sent with PrinterInfo (PrinterInfoType in the reference). */
enum class NiimbotPrinterInfoType(val value: Int) {
    DENSITY(1),
    SPEED(2),
    LABEL_TYPE(3),
    LANGUAGE(6),
    AUTO_SHUTDOWN_TIME(7),
    PRINTER_MODEL_ID(8),
    SOFTWARE_VERSION(9),
    BATTERY_CHARGE_LEVEL(10),
    SERIAL_NUMBER(11),
    HARDWARE_VERSION(12),
    BLUETOOTH_ADDRESS(13),
    PRINT_MODE(14),
    AREA(15),
}

/** Sent with Heartbeat (HeartbeatType in the reference). */
enum class NiimbotHeartbeatType(val value: Int) {
    ADVANCED_1(1),
    BASIC(2),
    PRINTER_INFO(3),
    ADVANCED_2(4),
}

/** Sent with PrintStart (PageColorType in the reference). Only single colour is encoded here. */
enum class NiimbotPageColor(val value: Int) {
    SINGLE_COLOR(0),
    DOUBLE_COLOR(1),
    SINGLE_COLOR_ALT(2),
    GRAYSCALE(3),
}

/** In_Connect status byte (ConnectResult in the reference). Unknown values are kept as-is. */
data class NiimbotConnectResult(val value: Int) {
    override fun toString(): String = when (value) {
        0 -> "disconnect"
        1 -> "connected"
        2 -> "connectedNew"
        3 -> "connectedV3"
        90 -> "firmwareErrors"
        else -> "unknown($value)"
    }

    companion object {
        val DISCONNECT = NiimbotConnectResult(0)
        val CONNECTED = NiimbotConnectResult(1)
        val CONNECTED_NEW = NiimbotConnectResult(2)
        val CONNECTED_V3 = NiimbotConnectResult(3)
        val FIRMWARE_ERRORS = NiimbotConnectResult(90)
    }
}

/** In_PrintError codes (PrinterErrorCode in the reference). A class so unknown codes survive. */
data class NiimbotPrinterErrorCode(val value: Int) {
    /** Reference enum name, e.g. "coverOpen", or "unknown(0x42)". */
    val name: String
        get() = NAMES[value] ?: "unknown(0x${NiimbotHex.byte(value)})"

    override fun toString(): String = "$name ($value)"

    companion object {
        val COVER_OPEN = NiimbotPrinterErrorCode(0x01)
        val LACK_PAPER = NiimbotPrinterErrorCode(0x02)
        val LOW_BATTERY = NiimbotPrinterErrorCode(0x03)
        val USER_CANCEL = NiimbotPrinterErrorCode(0x05)
        val OVERHEAT = NiimbotPrinterErrorCode(0x07)
        val PRINTER_BUSY = NiimbotPrinterErrorCode(0x09)

        private val NAMES = mapOf(
            0x01 to "coverOpen", 0x02 to "lackPaper", 0x03 to "lowBattery", 0x04 to "batteryException",
            0x05 to "userCancel", 0x06 to "dataError", 0x07 to "overheat", 0x08 to "paperOutException",
            0x09 to "printerBusy", 0x0A to "noPrinterHead", 0x0B to "temperatureLow", 0x0C to "printerHeadLoose",
            0x0D to "noRibbon", 0x0E to "wrongRibbon", 0x0F to "usedRibbon", 0x10 to "wrongPaper",
            0x11 to "setPaperFail", 0x12 to "setPrintModeFail", 0x13 to "setPrintDensityFail",
            0x14 to "writeRfidFail", 0x15 to "setMarginFail", 0x16 to "communicationException",
            0x17 to "disconnect", 0x18 to "canvasParameterError", 0x19 to "rotationParameterException",
            0x1A to "jsonParameterException", 0x1B to "b3sAbnormalPaperOutput", 0x1C to "eCheckPaper",
            0x1D to "rfidTagNotWritten", 0x1E to "setPrintDensityNoSupport", 0x1F to "setPrintModeNoSupport",
            0x20 to "setPrintLabelMaterialError", 0x21 to "setPrintLabelMaterialNoSupport",
            0x22 to "notSupportWrittenRfid", 0x32 to "illegalPage", 0x33 to "illegalRibbonPage",
            0x34 to "receiveDataTimeout", 0x35 to "nonDedicatedRibbon",
        )
    }
}

/** "Black pixel count" section mode for bitmap row packets (countsMode in the reference). */
enum class NiimbotPixelCountMode {
    /** Split when the row fits the print head, else total. */
    AUTO,
    SPLIT,
    TOTAL,
}

/** Result of [NiimbotPacketBuilder.countPixelsForBitmapPacket]. */
class NiimbotPixelCount(val total: Int, val parts: ByteArray)

/**
 * Packet builders mirroring the reference PacketGenerator (only what the print flow needs). Every
 * builder validates its arguments and throws [NiimbotError] instead of producing a frame that would
 * overflow a u16 field, the repeat byte or the 255-byte payload limit.
 */
object NiimbotPacketBuilder {
    /** Big-endian u16, as Utils.u16ToBytes. */
    fun u16(value: Int): ByteArray {
        if (value < 0 || value > 0xFFFF) throw NiimbotError.InvalidArgument("$value does not fit in u16")
        return byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())
    }

    private fun u8(value: Int, what: String): Byte {
        if (value < 0 || value > 0xFF) throw NiimbotError.InvalidArgument("$what $value does not fit in u8")
        return value.toByte()
    }

    private fun make(command: Int, data: ByteArray): NiimbotPacket {
        val packet = NiimbotPacket(command, data)
        packet.validate()
        return packet
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    fun connect() = NiimbotPacket(NiimbotCommand.CONNECT, bytes(1))
    fun printerStatusData() = NiimbotPacket(NiimbotCommand.PRINTER_STATUS_DATA, bytes(1))
    fun printerInfo(type: NiimbotPrinterInfoType) = NiimbotPacket(NiimbotCommand.PRINTER_INFO, bytes(type.value))
    fun heartbeat(type: NiimbotHeartbeatType) = NiimbotPacket(NiimbotCommand.HEARTBEAT, bytes(type.value))

    fun setDensity(value: Int) = make(NiimbotCommand.SET_DENSITY, byteArrayOf(u8(value, "density")))
    fun setLabelType(value: NiimbotLabelType) = NiimbotPacket(NiimbotCommand.SET_LABEL_TYPE, bytes(value.value))

    /** D110 task. */
    fun printStart1b() = NiimbotPacket(NiimbotCommand.PRINT_START, bytes(1))

    /** B1 task: `[total u16, 0, 0, 0, 0, pageColor]`. */
    fun printStart7b(totalPages: Int, pageColor: NiimbotPageColor = NiimbotPageColor.SINGLE_COLOR): NiimbotPacket =
        make(NiimbotCommand.PRINT_START, u16(totalPages) + bytes(0, 0, 0, 0, pageColor.value))

    /** D110M V4 task: `[total u16, 0, 0, 0, 0, pageColor, speed, someFlag]`. */
    fun printStart9b(
        totalPages: Int,
        pageColor: NiimbotPageColor = NiimbotPageColor.SINGLE_COLOR,
        speed: Int = 0,
        someFlag: Boolean = false,
    ): NiimbotPacket =
        make(NiimbotCommand.PRINT_START, u16(totalPages) + bytes(0, 0, 0, 0, pageColor.value, speed, if (someFlag) 1 else 0))

    fun printStatus() = NiimbotPacket(NiimbotCommand.PRINT_STATUS, bytes(1))
    fun printEnd() = NiimbotPacket(NiimbotCommand.PRINT_END, bytes(1))
    fun pageStart() = NiimbotPacket(NiimbotCommand.PAGE_START, bytes(1))
    fun pageEnd() = NiimbotPacket(NiimbotCommand.PAGE_END, bytes(1))
    fun printClear() = NiimbotPacket(NiimbotCommand.PRINT_CLEAR, bytes(1))

    /** D110 task: `[rows u16, cols u16]`. */
    fun setPageSize4b(rows: Int, cols: Int): NiimbotPacket =
        make(NiimbotCommand.SET_PAGE_SIZE, u16(rows) + u16(cols))

    /** B1 task: `[rows u16, cols u16, copies u16]`. */
    fun setPageSize6b(rows: Int, cols: Int, copies: Int): NiimbotPacket =
        make(NiimbotCommand.SET_PAGE_SIZE, u16(rows) + u16(cols) + u16(copies))

    /** D110M V4 task: `[rows u16, cols u16, copies u16, cutHeight u16, cutType, 0x00, sendAll, partHeight u16]`. */
    fun setPageSize13b(
        rows: Int,
        cols: Int,
        copies: Int,
        cutHeight: Int = 0,
        cutType: Int = 0,
        sendAll: Int = 0,
        partHeight: Int = 0,
    ): NiimbotPacket = make(
        NiimbotCommand.SET_PAGE_SIZE,
        u16(rows) + u16(cols) + u16(copies) + u16(cutHeight) + bytes(cutType, 0, sendAll) + u16(partHeight),
    )

    fun setPrintQuantity(quantity: Int) = make(NiimbotCommand.PRINT_QUANTITY, u16(quantity))

    private fun repeatByte(repeatCount: Int): Byte {
        if (repeatCount < 1 || repeatCount > 255) throw NiimbotError.InvalidArgument("repeat count $repeatCount outside 1...255")
        return repeatCount.toByte()
    }

    /** `[row u16, repeats]`; repeats must be 1...255. */
    fun printEmptyRow(row: Int, repeatCount: Int): NiimbotPacket =
        make(NiimbotCommand.PRINT_EMPTY_ROW, u16(row) + byteArrayOf(repeatByte(repeatCount)))

    /** `[row u16, counts(3), repeats, rowData...]`. */
    fun printBitmapRow(
        row: Int,
        repeatCount: Int,
        rowData: ByteArray,
        printheadPixels: Int,
        countsMode: NiimbotPixelCountMode = NiimbotPixelCountMode.AUTO,
    ): NiimbotPacket {
        val counts = countPixelsForBitmapPacket(rowData, printheadPixels, countsMode)
        return make(
            NiimbotCommand.PRINT_BITMAP_ROW,
            u16(row) + counts.parts + byteArrayOf(repeatByte(repeatCount)) + rowData,
        )
    }

    /**
     * `[row u16, counts(3), repeats, pixelIndex u16...]`. The printer powers off with > 6 indexes, so
     * this throws if the row has more than 6 black pixels.
     */
    fun printBitmapRowIndexed(
        row: Int,
        repeatCount: Int,
        rowData: ByteArray,
        printheadPixels: Int,
        countsMode: NiimbotPixelCountMode = NiimbotPixelCountMode.AUTO,
    ): NiimbotPacket {
        val counts = countPixelsForBitmapPacket(rowData, printheadPixels, countsMode)
        if (counts.total > 6) throw NiimbotError.InvalidArgument("black pixel count > 6 (${counts.total}) in indexed row")
        return make(
            NiimbotCommand.PRINT_BITMAP_ROW_INDEXED,
            u16(row) + counts.parts + byteArrayOf(repeatByte(repeatCount)) + indexPixels(rowData),
        )
    }

    /**
     * Packets for one encoder run. Runs longer than 255 rows are split into several packets (row number
     * advanced by each chunk). Indexed rows are used when the run has <= 6 black pixels.
     */
    fun rowPackets(
        run: NiimbotImageRow,
        printheadPixels: Int,
        countsMode: NiimbotPixelCountMode = NiimbotPixelCountMode.AUTO,
    ): List<NiimbotPacket> {
        if (run.repeatCount < 1) throw NiimbotError.InvalidArgument("row run at ${run.rowNumber} has repeat count ${run.repeatCount}")
        val packets = ArrayList<NiimbotPacket>()
        var row = run.rowNumber
        var remaining = run.repeatCount
        when (run.kind) {
            NiimbotImageRow.Kind.VOID -> while (remaining > 0) {
                val count = minOf(255, remaining)
                packets.add(printEmptyRow(row, count))
                row += count
                remaining -= count
            }

            NiimbotImageRow.Kind.PIXELS -> {
                val rowData = run.data ?: throw NiimbotError.InvalidArgument("pixel row run at ${run.rowNumber} has no data")
                val indexed = run.blackPixelCount <= 6 &&
                    countPixelsForBitmapPacket(rowData, 0, NiimbotPixelCountMode.TOTAL).total <= 6
                while (remaining > 0) {
                    val count = minOf(255, remaining)
                    packets.add(
                        if (indexed) printBitmapRowIndexed(row, count, rowData, printheadPixels, countsMode)
                        else printBitmapRow(row, count, rowData, printheadPixels, countsMode),
                    )
                    row += count
                    remaining -= count
                }
            }
        }
        return packets
    }

    /** All row packets for a page, in order (writeImageDataSingleColor in the reference). */
    fun imagePackets(
        image: NiimbotEncodedImage,
        printheadPixels: Int,
        countsMode: NiimbotPixelCountMode = NiimbotPixelCountMode.AUTO,
    ): List<NiimbotPacket> = image.rowRuns.flatMap { rowPackets(it, printheadPixels, countsMode) }

    /**
     * Port of Utils.countPixelsForBitmapPacket. Split mode cuts the row into three chunks of
     * `printheadPixels / 8 / 3` bytes and counts the set bits of each (truncated to a byte). Total mode
     * (quirk kept from the reference): parts are `[0, totalLow, totalHigh]`.
     */
    fun countPixelsForBitmapPacket(
        buffer: ByteArray,
        printheadPixels: Int,
        mode: NiimbotPixelCountMode = NiimbotPixelCountMode.AUTO,
    ): NiimbotPixelCount {
        val chunkSize = maxOf(0, printheadPixels) / 8 / 3
        var split = buffer.size <= chunkSize * 3
        if (mode == NiimbotPixelCountMode.TOTAL) split = false

        var total = 0
        val parts = intArrayOf(0, 0, 0)
        for (byteIndex in buffer.indices) {
            val value = buffer[byteIndex].toInt() and 0xFF
            if (value == 0) continue
            val bits = Integer.bitCount(value)
            total += bits
            if (split && chunkSize > 0) {
                val chunkIndex = byteIndex / chunkSize
                if (chunkIndex <= 2) parts[chunkIndex] += bits
            }
        }
        if (split) {
            return NiimbotPixelCount(total, byteArrayOf(parts[0].toByte(), parts[1].toByte(), parts[2].toByte()))
        }
        // u16ToBytes gives [high, low]; the reference then writes [0, low, high].
        return NiimbotPixelCount(total, byteArrayOf(0, total.toByte(), (total shr 8).toByte()))
    }

    /** Port of ImageEncoder.indexPixels: big-endian u16 index of every set bit, MSB of byte 0 first. */
    fun indexPixels(data: ByteArray): ByteArray {
        val result = ArrayList<Byte>()
        for (bytePos in data.indices) {
            val value = data[bytePos].toInt() and 0xFF
            if (value == 0) continue
            for (bitPos in 0 until 8) {
                if (value and (0x80 shr bitPos) != 0) {
                    val index = bytePos * 8 + bitPos
                    result.add(((index shr 8) and 0xFF).toByte())
                    result.add((index and 0xFF).toByte())
                }
            }
        }
        return result.toByteArray()
    }
}
