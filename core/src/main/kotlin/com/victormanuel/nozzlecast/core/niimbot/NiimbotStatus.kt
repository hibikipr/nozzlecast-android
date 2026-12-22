package com.victormanuel.nozzlecast.core.niimbot

import java.util.Locale

// Ported from niimbluelib by MultiMote (MIT License), https://github.com/MultiMote/niimbluelib
// src/packets/packet_parser.ts (PacketParser) and src/packets/dto.ts.
// Like the reference, parsers check payload length only, not the response command id.

/** In_PrintStatus (0xB3) payload. */
data class NiimbotPrintStatus(
    /** Pages printed so far (u16). */
    val page: Int,
    val pagePrintProgress: Int,
    val pageFeedProgress: Int,
    /** Error byte, only present when the payload is 10 bytes long; 0 otherwise. */
    val error: Int,
) {
    companion object {
        fun parse(packet: NiimbotPacket): NiimbotPrintStatus {
            val d = packet.data
            if (d.size < 4) throw NiimbotError.UnexpectedResponse("print status needs >= 4 bytes, got ${d.size}")
            val page = u8(d, 0) shl 8 or u8(d, 1)
            val error = if (d.size == 10) u8(d, 6) else 0
            return NiimbotPrintStatus(page, u8(d, 2), u8(d, 3), error)
        }
    }
}

/** In_PrinterStatusData (0xB5) payload. */
data class NiimbotPrinterStatusData(
    /** 0 when the payload is shorter than 13 bytes or the version number is below 204. */
    val protocolVersion: Int,
    val supportColor: Boolean,
) {
    companion object {
        /** `n = data[11] * 100 + data[12]`: 204..<300 -> 3, 300..<302 -> 4, >= 302 -> 5. */
        fun protocolVersion(statusNumber: Int): Int = when {
            statusNumber in 204..299 -> 3
            statusNumber in 300..301 -> 4
            statusNumber >= 302 -> 5
            else -> 0
        }

        fun parse(packet: NiimbotPacket): NiimbotPrinterStatusData {
            val d = packet.data
            if (d.size < 13) return NiimbotPrinterStatusData(0, false)
            val n = u8(d, 11) * 100 + u8(d, 12)
            return NiimbotPrinterStatusData(protocolVersion(n), u8(d, 10) > 0)
        }
    }
}

/** Reply to Heartbeat(PRINTER_INFO): the payload must be exactly 10 bytes. */
data class NiimbotHeartbeatPrinterInfo(
    val hardwareVersion: String,
    val softwareVersion: String,
    val printheadWidth: Int,
    val resolutionClass: Int,
    val printheadAlignment: Int,
    val supportsRfid: Boolean,
    val supportsWriteRfid: Boolean,
) {
    companion object {
        fun parse(packet: NiimbotPacket): NiimbotHeartbeatPrinterInfo {
            val d = packet.data
            if (d.size != 10) throw NiimbotError.UnexpectedResponse("heartbeat printer info needs 10 bytes, got ${d.size}")
            return NiimbotHeartbeatPrinterInfo(
                hardwareVersion = NiimbotParse.version(u8(d, 0), u8(d, 1)),
                softwareVersion = NiimbotParse.version(u8(d, 2), u8(d, 3)),
                printheadWidth = u8(d, 4) shl 8 or u8(d, 5),
                resolutionClass = u8(d, 6),
                printheadAlignment = u8(d, 7),
                supportsRfid = u8(d, 8) != 0,
                supportsWriteRfid = u8(d, 9) != 0,
            )
        }
    }
}

internal fun u8(bytes: ByteArray, index: Int): Int = bytes[index].toInt() and 0xFF

/** Small single-value parsers. */
object NiimbotParse {
    /** `(minor / 100 + major).toFixed(2)`. */
    fun version(major: Int, minor: Int): String = String.format(Locale.ROOT, "%.2f", major + minor / 100.0)

    /** In_Connect: first byte. */
    fun connectResult(packet: NiimbotPacket): NiimbotConnectResult {
        if (packet.data.isEmpty()) throw NiimbotError.UnexpectedResponse("empty connect response")
        return NiimbotConnectResult(u8(packet.data, 0))
    }

    /** PrinterInfo(PRINTER_MODEL_ID): 1 byte -> `b0 << 8`, 2 bytes -> big-endian u16. */
    fun modelId(packet: NiimbotPacket): Int {
        val d = packet.data
        return when (d.size) {
            1 -> u8(d, 0) shl 8
            2 -> u8(d, 0) shl 8 or u8(d, 1)
            else -> throw NiimbotError.UnexpectedResponse("model id needs 1 or 2 bytes, got ${d.size}")
        }
    }

    /** PrinterInfo(BATTERY_CHARGE_LEVEL): one byte; values 0...4 are quarters (x25). */
    fun batteryLevel(packet: NiimbotPacket): Int {
        val d = packet.data
        if (d.size != 1) throw NiimbotError.UnexpectedResponse("battery level needs 1 byte, got ${d.size}")
        val value = u8(d, 0)
        return if (value <= 4) value * 25 else value
    }

    /** PageStart / PageEnd / PrintEnd replies: one byte, 1 = accepted. */
    fun boolean(packet: NiimbotPacket): Boolean {
        val d = packet.data
        if (d.size != 1) throw NiimbotError.UnexpectedResponse("boolean response needs 1 byte, got ${d.size}")
        return u8(d, 0) == 1
    }

    /** In_PrintError: one error-code byte. */
    fun printError(packet: NiimbotPacket): NiimbotPrinterErrorCode =
        NiimbotPrinterErrorCode(if (packet.data.isEmpty()) 0 else u8(packet.data, 0))
}
