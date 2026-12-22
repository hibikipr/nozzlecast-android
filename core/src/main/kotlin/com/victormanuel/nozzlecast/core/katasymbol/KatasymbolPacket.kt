package com.victormanuel.nozzlecast.core.katasymbol

// Frame layouts ported from the reference web driver khromov/supvan-katasymbol-printer-web-ui (MIT):
// src/lib/printer/families/t5080-bt.ts (btCommandFrame, FrameChannel) and families/t15.ts
// (t15DataFrames), which follow the Katasymbol and SUPRINT Android apps. Kotlin port of the iOS app's
// KatasymbolPacket.swift.

/** Command bytes the E11 print flow uses. */
object KatasymbolCommand {
    const val BUFFER_FULL = 0x10
    const val INQUIRY_STATUS = 0x11
    const val CHECK_DEVICE = 0x12
    const val START_PRINT = 0x13
    const val STOP_PRINT = 0x14
    const val READ_DEVICE_NAME = 0x16
    const val START_READ_MATERIAL = 0x18
    const val READ_DPI = 0x22
    const val RETURN_MATERIAL = 0x30
    const val BLUETOOTH_CONTROL = 0x37
    const val SET_HORIZONTAL_SHIFT = 0x38
    const val SET_VERTICAL_SHIFT = 0x39
    const val NEXT_FRAME_BULK = 0x5C
}

/** Thrown by [KatasymbolLink.receive] when nothing arrived in time. */
class KatasymbolLinkTimeout : Exception("No data from the printer in time")

object KatasymbolPacket {
    /**
     * 16-byte command frame: `7E 5A 0C 00 10 01 AA <cmd> <sum LE> 00 01 <a LE16> <b LE16>`, the sum
     * taken over bytes 10..15.
     */
    fun command(command: Int, a: Int = 0, b: Int = 0): ByteArray {
        val f = intArrayOf(
            0x7E, 0x5A, 0x0C, 0x00, 0x10, 0x01, 0xAA, command and 0xFF, 0, 0,
            0x00, 0x01, a and 0xFF, (a shr 8) and 0xFF, b and 0xFF, (b shr 8) and 0xFF,
        )
        val s = sum16(f, 10, 16)
        f[8] = s and 0xFF
        f[9] = (s shr 8) and 0xFF
        return ByteArray(16) { f[it].toByte() }
    }

    /**
     * Splits an LZMA stream into 512-byte data frames:
     * `7E 5A FC 01 10 02 | AA BB <sum LE> <index> <count> <500 data bytes>`, the sum over index..end.
     * Like the apps, one frame buffer is reused, so the unused end of a short last frame repeats the
     * previous frame's bytes (and counts in its checksum).
     */
    fun dataFrames(stream: ByteArray): List<ByteArray> {
        val count = (stream.size + 499) / 500
        val inner = IntArray(506)
        inner[0] = 0xAA
        inner[1] = 0xBB
        val frames = ArrayList<ByteArray>()
        for (i in 0 until count) {
            inner[4] = i and 0xFF
            inner[5] = count and 0xFF
            val from = i * 500
            val to = minOf(stream.size, (i + 1) * 500)
            for (k in 0 until (to - from)) inner[6 + k] = stream[from + k].toInt() and 0xFF
            val s = sum16(inner, 4, 506)
            inner[2] = s and 0xFF
            inner[3] = (s shr 8) and 0xFF
            val frame = ByteArray(512)
            val head = intArrayOf(0x7E, 0x5A, 0xFC, 0x01, 0x10, 0x02)
            for (k in head.indices) frame[k] = head[k].toByte()
            for (k in inner.indices) frame[6 + k] = inner[k].toByte()
            frames.add(frame)
        }
        return frames
    }

    private fun sum16(bytes: IntArray, from: Int, to: Int): Int {
        var s = 0
        for (i in from until to) s += bytes[i]
        return s and 0xFFFF
    }

    /** Lowercase hex with spaces, for the debug log. Long input is cut to [limit] bytes. */
    fun hex(bytes: ByteArray, limit: Int = 32): String {
        val shown = bytes.take(limit).joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }
        return if (bytes.size > limit) "$shown … (${bytes.size} bytes)" else shown
    }
}

/**
 * Reassembles reply frames (`7E 5A`, length u16 LE at 2..3, plus 4) from notification chunks, which may
 * hold part of a frame or several. Resynchronises on the next `7E 5A` after garbage.
 */
class KatasymbolFrameParser {
    private var pending = ByteArray(0)

    fun push(chunk: ByteArray): List<ByteArray> {
        pending += chunk
        val frames = ArrayList<ByteArray>()
        var i = 0
        while (true) {
            while (i + 1 < pending.size && !(pending[i] == 0x7E.toByte() && pending[i + 1] == 0x5A.toByte())) i++
            if (i + 4 > pending.size) break
            val total = (pending[i + 2].toInt() and 0xFF) or ((pending[i + 3].toInt() and 0xFF) shl 8)
            val size = total + 4
            if (size < 8 || size > 2048) {
                i++
                continue
            }
            if (i + size > pending.size) break
            frames.add(pending.copyOfRange(i, i + size))
            i += size
        }
        pending = pending.copyOfRange(minOf(i, pending.size), pending.size)
        return frames
    }

    fun reset() {
        pending = ByteArray(0)
    }
}
