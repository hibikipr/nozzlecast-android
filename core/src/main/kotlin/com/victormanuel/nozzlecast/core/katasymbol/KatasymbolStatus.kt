package com.victormanuel.nozzlecast.core.katasymbol

import kotlin.math.roundToInt

/**
 * What the printer reports for `INQUIRY_STA` (0x11): status bytes at 14..19, pages printed at 18..19,
 * battery millivolts at 24..25. Ported from `parseE11Status` in the reference driver.
 */
data class KatasymbolStatus(
    val raw: ByteArray,
    val bufferFull: Boolean,
    val busy: Boolean,
    val printing: Boolean,
    val coverOpen: Boolean,
    val charging: Boolean,
    val pagesPrinted: Int,
    val errors: List<String>,
    val warnings: List<String>,
    val batteryVolts: Double?,
) {
    private val statusBytes: IntArray
        get() = if (raw.size >= 20) IntArray(6) { raw[14 + it].toInt() and 0xFF } else IntArray(0)

    /** The six status bytes, as hex, for the debug log. */
    val statusBytesHex: String
        get() = KatasymbolPacket.hex(ByteArray(statusBytes.size) { statusBytes[it].toByte() })

    /**
     * What stops a job (`devE11CheckErrMsg`). While [sending], the printer also must not have dropped out
     * of printing.
     */
    fun printError(sending: Boolean): String? {
        val b = statusBytes
        if (b.size != 6) return null
        if (b[2] and 0x08 != 0) return "Cover is open"
        if (b[3] and 0x01 != 0) return "No label tape installed"
        if (b[0] and 0x02 != 0) return "No label tape installed"
        if (b[0] and 0x04 != 0) return "Labels used up"
        if (b[0] and 0x40 != 0) return "Low battery, please charge"
        if (sending && !busy && !printing) return "Printing was stopped on the device"
        return null
    }

    override fun equals(other: Any?): Boolean = other is KatasymbolStatus && raw.contentEquals(other.raw)
    override fun hashCode(): Int = raw.contentHashCode()

    companion object {
        /** Whether a reply is long enough to be a status reply. */
        fun isComplete(frame: ByteArray): Boolean = frame.size >= 20

        fun parse(f: ByteArray): KatasymbolStatus {
            val padded = if (f.size < 20) f + ByteArray(20 - f.size) else f
            val b = IntArray(6) { padded[14 + it].toInt() and 0xFF }
            val errors = ArrayList<String>()
            val warnings = ArrayList<String>()
            var volts: Double? = null
            val base = KatasymbolStatus(
                raw = f,
                bufferFull = b[0] and 0x01 != 0,
                busy = b[1] and 0x04 != 0,
                printing = b[2] and 0x40 != 0,
                coverOpen = b[2] and 0x08 != 0,
                charging = b[2] and 0x10 != 0,
                pagesPrinted = b[4] or (b[5] shl 8),
                errors = errors,
                warnings = warnings,
                batteryVolts = null,
            )
            base.printError(sending = false)?.let { errors.add(it) }
            if (b[0] and 0x08 != 0) warnings.add("Label not recognized")
            if (f.size >= 26) {
                // Like the app, round to hundredths of a volt before comparing.
                val mv = (f[24].toInt() and 0xFF) or ((f[25].toInt() and 0xFF) shl 8)
                val v = (mv / 10.0).roundToInt() / 100.0
                if (v > 0) {
                    volts = v
                    if (batteryIsLow(v) && errors.isEmpty()) warnings.add("Low battery, please charge")
                }
            }
            return base.copy(batteryVolts = volts)
        }

        /** Battery bars from the one- or two-cell scale; the printer reports one cell (about 4 V). */
        private fun batteryIsLow(volts: Double): Boolean {
            if (volts > 5) return listOf(6.8, 7.4, 7.6, 7.88).none { volts > it }
            val level = listOf(3.7, 3.8, 3.9, 3.95).count { volts > it }
            return level == 1
        }
    }
}

/** The tape in the printer (`RETURN_MAT`, 0x30), read the way `getE11Material` does. */
data class KatasymbolTape(
    val labelId: Int,
    val dieCut: Boolean,
    val gap: Int,
    val widthMm: Int,
    val lengthMm: Int,
    val uuidHex: String,
) {
    companion object {
        /** null for a short reply or a tape without a chip (an all-zero code and not the custom-tape id). */
        fun parse(f: ByteArray): KatasymbolTape? {
            if (f.size < 43) return null
            fun hex(from: Int, len: Int) = (from until from + len).joinToString("") { "%02X".format(f[it].toInt() and 0xFF) }
            fun u(i: Int) = f[i].toInt() and 0xFF
            val labelId = u(37) or (u(38) shl 8)
            if (hex(29, 8).startsWith("0000000000000") && labelId != 21930) return null
            val type = u(39)
            val gap = u(42)
            return KatasymbolTape(
                labelId = labelId,
                dieCut = type == 1 || type == 129,
                gap = if (gap > 8) 3 else gap,
                widthMm = minOf(15, u(40)),
                lengthMm = u(41),
                uuidHex = hex(22, 7),
            )
        }
    }
}

/** The printer's dot pitch from `READ_DPI` (0x22): hundredths of a dot per mm at 22..23, 8 unless it reports 7.00..8.00. */
fun katasymbolDotsPerMm(reply: ByteArray?): Double {
    if (reply == null || reply.size < 24) return 8.0
    val v = (reply[22].toInt() and 0xFF) or ((reply[23].toInt() and 0xFF) shl 8)
    return if (v in 700..800) v / 100.0 else 8.0
}
