package com.victormanuel.nozzlecast.core.niimbot

// Port of niimbluelib's ImageEncoder.encode (single colour, no "check" rows).
// Reference: https://github.com/MultiMote/niimbluelib, src/utils/image_encoder.ts (MIT).
// Kotlin port of the iOS app's LabelBitmap, NiimbotEncodedImage and NiimbotImageEncoder.

/** A 1-bit-per-pixel label image, row-major, `true` = black. [width] runs along the feed direction. */
class LabelBitmap(val width: Int, val height: Int) {
    private val pixels = BooleanArray(maxOf(0, width) * maxOf(0, height))

    /** Out-of-range coordinates read as white and ignore writes. */
    operator fun get(x: Int, y: Int): Boolean =
        if (x < 0 || y < 0 || x >= width || y >= height) false else pixels[y * width + x]

    operator fun set(x: Int, y: Int, value: Boolean) {
        if (x < 0 || y < 0 || x >= width || y >= height) return
        pixels[y * width + x] = value
    }

    val blackPixelCount: Int get() = pixels.count { it }

    /** Debug/test helper: one line per row, '#' = black, '.' = white. */
    fun asciiArt(): String = (0 until height).joinToString("\n") { y ->
        (0 until width).joinToString("") { x -> if (pixels[y * width + x]) "#" else "." }
    }

    companion object {
        /** [argb] is Android's packed `0xAARRGGBB` per pixel, row-major. Composited onto white, black below [threshold]. */
        fun fromArgb(argb: IntArray, width: Int, height: Int, threshold: Int = 128): LabelBitmap {
            require(argb.size == width * height) { "argb.size must equal width * height" }
            val bitmap = LabelBitmap(width, height)
            for (i in argb.indices) {
                val p = argb[i]
                val alpha = ((p ushr 24) and 0xFF) / 255.0
                fun channel(shift: Int) = ((p shr shift) and 0xFF) * alpha + 255.0 * (1.0 - alpha)
                val luminance = 0.299 * channel(16) + 0.587 * channel(8) + 0.114 * channel(0)
                bitmap.pixels[i] = luminance < threshold
            }
            return bitmap
        }
    }
}

/** One run of identical rows in the page bitmap, in printer orientation. */
class NiimbotImageRow(
    val kind: Kind,
    /** First row index of the run (0-based, in printer orientation). */
    val rowNumber: Int,
    /** How many consecutive identical rows this run covers. */
    var repeatCount: Int,
    /** Number of black pixels in ONE row of the run. 0 for [Kind.VOID]. */
    val blackPixelCount: Int,
    /** Packed 1-bit row data, MSB first, `cols / 8` bytes; null for [Kind.VOID]. */
    val data: ByteArray?,
) {
    enum class Kind {
        /** All-white rows: sent as PrintEmptyRow. */
        VOID,

        /** Rows with ink: sent as PrintBitmapRowIndexed (<= 6 black pixels) or PrintBitmapRow. */
        PIXELS,
    }
}

/** A page ready to be turned into print-session packets. */
class NiimbotEncodedImage(
    /** Width across the print head in pixels, padded up to a multiple of 8. */
    val cols: Int,
    /** Length along the feed direction in pixels (number of rows). */
    val rows: Int,
    val rowRuns: List<NiimbotImageRow>,
)

/** How the reading-orientation bitmap is mapped onto the printer's row/column grid. */
enum class NiimbotImageRotation {
    /** niimbluelib printDirection "left": printer image = source rotated 90 degrees clockwise. */
    CLOCKWISE_90,

    /** niimbluelib printDirection "top": printer row = source row, printer column = source column. */
    NONE,
}

object NiimbotImageEncoder {
    /** Maximum repeat count of one run (one packet). */
    const val MAX_REPEAT = 255

    /**
     * CLOCKWISE_90: printer row r / column c reads source (x = r, y = height - 1 - c); rows = source
     * width, cols = ceil(source height / 8) * 8. NONE: source (x = c, y = r). Columns beyond the source
     * are white padding. Consecutive identical rows merge into one run (split at 255); all-white rows
     * are [NiimbotImageRow.Kind.VOID].
     */
    fun encode(bitmap: LabelBitmap, rotation: NiimbotImageRotation = NiimbotImageRotation.CLOCKWISE_90): NiimbotEncodedImage {
        val rows: Int
        val originalCols: Int
        when (rotation) {
            NiimbotImageRotation.CLOCKWISE_90 -> {
                rows = bitmap.width
                originalCols = bitmap.height
            }
            NiimbotImageRotation.NONE -> {
                rows = bitmap.height
                originalCols = bitmap.width
            }
        }
        val cols = (originalCols + 7) / 8 * 8
        val bytesPerRow = cols / 8
        val runs = ArrayList<NiimbotImageRow>()

        for (row in 0 until rows) {
            val data = ByteArray(bytesPerRow)
            var black = 0
            for (col in 0 until originalCols) {
                val isBlack = when (rotation) {
                    NiimbotImageRotation.CLOCKWISE_90 -> bitmap[row, bitmap.height - 1 - col]
                    NiimbotImageRotation.NONE -> bitmap[col, row]
                }
                if (isBlack) {
                    data[col / 8] = (data[col / 8].toInt() or (0x80 shr (col % 8))).toByte()
                    black += 1
                }
            }
            val isVoid = black == 0
            val last = runs.lastOrNull()
            if (last != null) {
                val sameKind = (last.kind == NiimbotImageRow.Kind.VOID) == isVoid
                val sameData = isVoid || (last.data?.contentEquals(data) == true)
                if (sameKind && sameData && last.repeatCount < MAX_REPEAT) {
                    last.repeatCount += 1
                    continue
                }
            }
            runs.add(
                NiimbotImageRow(
                    kind = if (isVoid) NiimbotImageRow.Kind.VOID else NiimbotImageRow.Kind.PIXELS,
                    rowNumber = row,
                    repeatCount = 1,
                    blackPixelCount = black,
                    data = if (isVoid) null else data,
                ),
            )
        }
        return NiimbotEncodedImage(cols, rows, runs)
    }
}
