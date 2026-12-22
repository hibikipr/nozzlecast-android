package com.victormanuel.nozzlecast.core.katasymbol

import com.victormanuel.nozzlecast.core.niimbot.LabelBitmap

// Print-buffer layout ported from `families/e11.ts` in the reference web driver
// khromov/supvan-katasymbol-printer-web-ui (MIT), itself a port of the Katasymbol (1.4.29) and SUPRINT
// (1.5.0) Android apps' `G15Print` for the E11. Not verified on an E11 printer. Kotlin port of the iOS
// app's KatasymbolEncoder.swift.

object KatasymbolE11 {
    /** Dots across the print head. */
    const val HEAD_DOTS = 96

    /** Rows the apps draw into (11 mm), centred on the head. */
    const val PRINT_DOTS = 88

    /** Dots per millimetre (203 dpi). */
    const val DOTS_PER_MM = 8

    /** Blank millimetres at each end of a label that are fed rather than sent. */
    const val END_MARGIN_MM = 2
    val DENSITY_RANGE = 1..7
    const val DEFAULT_DENSITY = 4

    const val BUFFER_LENGTH = 4000
    const val MAX_COLUMNS = 332
    const val BYTES_PER_COLUMN = HEAD_DOTS / 8

    /** Page register byte 3, bits 0..1: the editors' "first paragraph white space" less one. */
    const val FIRST_CUT = 3

    /** Columns trimmed from each end of a label (the blank ends). */
    const val END_DOTS = END_MARGIN_MM * DOTS_PER_MM

    /**
     * Draw area for a label [lengthMm] long: the printer feeds the first and last 2 mm blank and the head
     * prints 88 of its 96 dots, so a design is laid out on 11 mm x (length - 4 mm) and [paddedForBlankEnds]
     * adds the blank ends back. Returns (widthMm, lengthMm).
     */
    fun designSize(labelLengthMm: Int): Pair<Int, Int> = Pair(PRINT_DOTS / DOTS_PER_MM, maxOf(labelLengthMm - 2 * END_MARGIN_MM, 1))

    /** [design] with [END_DOTS] blank columns added at each end, so the columns the printer drops are the added ones. */
    fun paddedForBlankEnds(design: LabelBitmap): LabelBitmap {
        val out = LabelBitmap(design.width + 2 * END_DOTS, design.height)
        for (y in 0 until design.height) for (x in 0 until design.width) if (design[x, y]) out[x + END_DOTS, y] = true
        return out
    }
}

class KatasymbolLabelBuffers(
    /** The 4000-byte print buffers before compression, in print order. */
    val buffers: List<ByteArray>,
    /** One LZMA stream per buffer. */
    val streams: List<ByteArray>,
)

class KatasymbolColumns(val bytes: ByteArray, val columns: Int)

object KatasymbolEncoder {
    /**
     * The label's dots as the head takes them: 12 bytes per column, row `r` in byte `r / 8`, bit `r % 8`
     * (`ImgConverter.GetAllBytes`), after centring the middle 88 rows of the design on the 96-dot head and
     * dropping [endDots] columns at either end. Column 0 prints first. Returns null when the label is too short.
     */
    fun columnBytes(bitmap: LabelBitmap, endDots: Int = KatasymbolE11.END_DOTS): KatasymbolColumns? {
        val cols = bitmap.width - 2 * endDots
        if (cols <= 0) return null
        val rows = minOf(bitmap.height, KatasymbolE11.PRINT_DOTS)
        val sourceTop = (bitmap.height - rows) / 2
        val top = (KatasymbolE11.HEAD_DOTS - rows) shr 1
        val bytes = ByteArray(cols * KatasymbolE11.BYTES_PER_COLUMN)
        for (r in 0 until rows) {
            val headRow = top + r
            for (c in 0 until cols) {
                if (bitmap[c + endDots, sourceTop + r]) {
                    val i = c * KatasymbolE11.BYTES_PER_COLUMN + (headRow shr 3)
                    bytes[i] = (bytes[i].toInt() or (1 shl (headRow and 7))).toByte()
                }
            }
        }
        return KatasymbolColumns(bytes, cols)
    }

    /**
     * Margin fields of the buffer header, in dots (`G15Print.initLZMADataB`, in Java float arithmetic):
     * continuous tape gets the end margin times the dots per mm on both sides, die-cut labels whatever the
     * label length leaves around the image, at least 4. Returns (left, right).
     */
    fun margins(lengthMm: Int, columns: Int, continuous: Boolean, dotsPerMm: Double = 8.0): Pair<Int, Int> {
        val f = dotsPerMm.toFloat()
        if (continuous) {
            val m = (KatasymbolE11.END_MARGIN_MM.toFloat() * f).toInt()
            return Pair(m, m)
        }
        val span = lengthMm.toFloat() * f - columns.toFloat()
        val left = (span / 2).toInt()
        val right = (span - left.toFloat()).toInt()
        return Pair(maxOf(4, left), maxOf(4, right))
    }

    /**
     * One label's print buffers and their LZMA streams (`G15Print.initLZMADataB`). The 4000-byte buffer is
     * cleared for every label but not between its buffers, so a short last buffer keeps columns of the one
     * before beyond its length; every stream is the whole 4000 bytes.
     */
    fun encode(
        columns: KatasymbolColumns,
        density: Int,
        last: Boolean,
        margins: Pair<Int, Int>,
        compress: (ByteArray) -> ByteArray = KatasymbolLZMA::compress,
    ): KatasymbolLabelBuffers {
        val bpc = KatasymbolE11.BYTES_PER_COLUMN
        val total = columns.columns
        val buf = ByteArray(KatasymbolE11.BUFFER_LENGTH)
        val buffers = ArrayList<ByteArray>()
        val streams = ArrayList<ByteArray>()
        var current = 0
        while (current < total) {
            val pageStart = current == 0
            val cols = minOf(KatasymbolE11.MAX_COLUMNS, total - current)
            val pageEnd = current + cols == total
            for (k in 0 until cols * bpc) buf[14 + k] = columns.bytes[current * bpc + k]
            current += cols
            // Page register: start / end / job end flags, cut 0, no paper saving; first cut, density and material 1.
            buf[2] = ((if (pageStart) 0x02 else 0) or (if (pageEnd) 0x04 else 0) or (if (pageEnd && last) 0x08 else 0)).toByte()
            buf[3] = (KatasymbolE11.FIRST_CUT or ((density and 0xFF) shl 2) or (1 shl 6)).toByte()
            buf[4] = (cols and 0xFF).toByte()
            buf[5] = ((cols shr 8) and 0xFF).toByte()
            buf[6] = bpc.toByte()
            buf[8] = (margins.first and 0xFF).toByte()
            buf[9] = ((margins.first shr 8) and 0xFF).toByte()
            buf[10] = (margins.second and 0xFF).toByte()
            buf[11] = ((margins.second shr 8) and 0xFF).toByte()
            // Checksum: header bytes 2..13 plus the last byte of every full 256-byte block.
            val length = cols * bpc + 14
            var sum = 0
            for (j in 2 until 14) sum += buf[j].toInt() and 0xFF
            if (length >= 256) for (k in 1..(length / 256)) sum += buf[k * 256 - 1].toInt() and 0xFF
            buf[0] = (sum and 0xFF).toByte()
            buf[1] = ((sum shr 8) and 0xFF).toByte()
            val snapshot = buf.copyOf()
            buffers.add(snapshot)
            streams.add(compress(snapshot))
        }
        return KatasymbolLabelBuffers(buffers, streams)
    }
}
