package com.victormanuel.nozzlecast.core.niimbot

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Pure layout for a filament-spool label on a NIIMBOT D110. Decides WHAT goes WHERE on the canvas, as a
// person reads it (landscape). Text width comes from an injected measurer so this file stays free of
// Android graphics; the app-side renderer draws the result with real fonts. Kotlin port of the iOS
// app's SpoolLabelLayout.swift.

/** A label stock size. [widthMm] runs across the print head, [lengthMm] along the feed. */
data class LabelSize(val widthMm: Int, val lengthMm: Int) {
    /** The label is read landscape, so its length runs horizontally. */
    val canvasWidthPx: Int get() = lengthMm * PIXELS_PER_MM

    /** The label is read landscape, so its width across the head runs vertically. */
    val canvasHeightPx: Int get() = widthMm * PIXELS_PER_MM

    /** For UI text, for example "12 x 22 mm". */
    val displayName: String get() = "$widthMm x $lengthMm mm"

    companion object {
        /** The D110 prints at 203 dpi, which is 8 dots per millimetre. */
        const val PIXELS_PER_MM = 8

        val D110_12x22 = LabelSize(12, 22)
        val D110_12x30 = LabelSize(12, 30)
        val D110_12x40 = LabelSize(12, 40)
        val D110_12x50 = LabelSize(12, 50)
        val ALL_D110 = listOf(D110_12x22, D110_12x30, D110_12x40, D110_12x50)
    }
}

/** The text the label shows. Empty or whitespace-only fields are left off the label. */
data class SpoolLabelContent(
    /** Brand name, for example "Bambu Lab". Drawn bold. */
    val brand: String = "",
    /** Material line, for example "PLA Basic". Drawn bold. */
    val materialLine: String = "",
    /** Colour name. Drawn regular. */
    val colorName: String = "",
    /** Optional spool identifier, shown as "#<spoolId>" when [SpoolLabelOptions.showSpoolId] is set. */
    val spoolId: String? = null,
)

/** Switches and sizing limits for the layout. All geometry is in canvas pixels. */
data class SpoolLabelOptions(
    /** Whether to reserve a square on the right for a QR code. */
    val includeQr: Boolean = false,
    /** What the QR code encodes. The layout only reserves space for it; the renderer draws it from this value. */
    val qrPayload: String? = null,
    val showSpoolId: Boolean = false,
    val margin: Double = 4.0,
    /** Smallest font size before text is truncated with an ellipsis, in pixels. */
    val minFontSize: Double = 12.0,
    val maxFontSize: Double = 30.0,
    /**
     * When no QR code is placed, put the brand in a short header row at the top right (as a logo when
     * [brandLogoAspectRatio] is set, otherwise as bold text), with the spool number at the top left,
     * above a larger material line and the colour name.
     */
    val brandHeader: Boolean = false,
    /** Width divided by height of the brand's logo image, or null when the brand has no logo. */
    val brandLogoAspectRatio: Double? = null,
)

/** Semantic font weight for a label text line. */
enum class LabelFontWeight { REGULAR, SEMIBOLD, BOLD }

/** Returns the rendered width in pixels of `text` at `fontSize` for a semantic [weight]. */
fun interface LabelTextMeasurer {
    fun measure(text: String, fontSize: Double, weight: LabelFontWeight): Double
}

/** A rectangle on the canvas, in pixels, with its origin at the top left. */
data class LabelRect(val x: Double, val y: Double, val width: Double, val height: Double)

/** One line of text with its font size and slot. */
data class PlacedLabelText(
    /** The text to draw. May be shortened with a trailing ellipsis. */
    val text: String,
    val bold: Boolean,
    val fontSize: Double,
    /** The text box. Its height is the line's slot height. */
    val frame: LabelRect,
    /** True when [text] was shortened to fit. */
    val wasTruncated: Boolean,
    val weight: LabelFontWeight = if (bold) LabelFontWeight.BOLD else LabelFontWeight.REGULAR,
)

/** The complete placement of a spool label. */
data class SpoolLabelLayout(
    val canvasWidth: Int,
    val canvasHeight: Int,
    /** Text lines, top to bottom, in reading order. */
    val lines: List<PlacedLabelText>,
    /** Where the QR code goes, or null when there is none. */
    val qrFrame: LabelRect?,
    /** Why a requested QR code was left off, or null. */
    val qrOmittedReason: String?,
    /** Where the brand logo goes, only in the brand-header layout. */
    val logoFrame: LabelRect? = null,
) {
    companion object {
        /** Height of the brand-header row as a share of the inner height. */
        const val HEADER_HEIGHT_FRACTION = 0.27

        /** The most of the inner width the logo or brand text may take in the header row. */
        const val HEADER_BRAND_WIDTH_FRACTION = 0.55

        /** Share of the body (below the header) given to the material line. */
        const val HEADER_MATERIAL_FRACTION = 0.53

        /** Smallest module size, in pixels, that a QR code is drawn at. */
        const val MINIMUM_QR_MODULE_PIXELS = 2

        private val QR_CAPACITIES = intArrayOf(17, 32, 53, 78, 106, 134, 154, 192, 230, 271)

        /**
         * Modules per side of the smallest QR code (error correction L, byte mode) that holds [byteCount]
         * bytes, or null if it is longer than version 10 can. Used only to reserve space.
         */
        fun estimatedQrModules(byteCount: Int): Int? {
            for ((index, capacity) in QR_CAPACITIES.withIndex()) {
                if (byteCount <= capacity) return 21 + 4 * index
            }
            return null
        }

        fun make(content: SpoolLabelContent, size: LabelSize, options: SpoolLabelOptions, measure: LabelTextMeasurer): SpoolLabelLayout {
            val canvasW = size.canvasWidthPx.toDouble()
            val canvasH = size.canvasHeightPx.toDouble()

            // Clamp the margin so the inner area is never negative and every frame stays on the canvas.
            val marginLimit = min(canvasW, canvasH) / 2
            val margin = max(0.0, min(options.margin, marginLimit))
            val innerW = canvasW - 2 * margin
            val innerH = canvasH - 2 * margin

            val fields = textFields(content, options)

            // QR code: a square on the right, vertically centred, with a gap of `margin`. Its side is a whole
            // number of pixels per module; modules under 2 px don't scan off a thermal head, so then it's left off.
            var qrFrame: LabelRect? = null
            var qrOmittedReason: String? = null
            var textWidth = innerW
            val payload = (options.qrPayload ?: "").trim()
            if (options.includeQr && payload.isNotEmpty()) {
                val minimumTextArea = 0.45 * canvasW
                val maxSide = min(innerH, innerW - margin - minimumTextArea)
                val modules = estimatedQrModules(payload.toByteArray(Charsets.UTF_8).size)
                if (modules != null && maxSide >= modules * MINIMUM_QR_MODULE_PIXELS) {
                    val moduleSize = floor(maxSide / modules)
                    val side = modules * moduleSize
                    qrFrame = LabelRect(canvasW - margin - side, margin + (innerH - side) / 2, side, side)
                    textWidth = innerW - side - margin
                } else {
                    qrOmittedReason = "The label is too small for a scannable QR code plus text, so the QR code was left off."
                }
            }

            if (options.brandHeader && qrFrame == null) {
                return headerLayout(content, size, options, margin, measure, qrOmittedReason)
            }

            // Each semantic field receives a proportional slot and font scale so the material line leads the
            // hierarchy instead of letting a short colour name dominate. The material line is fitted first,
            // so a width-constrained material caps brand and colour too.
            val lines = ArrayList<PlacedLabelText>()
            if (fields.isNotEmpty()) {
                val minFont = options.minFontSize
                val totalWeight = fields.sumOf { it.slotWeight }
                var y = margin
                val bottom = margin + innerH

                val frames = ArrayList<LabelRect>()
                val startFonts = ArrayList<Double>()
                for ((index, field) in fields.withIndex()) {
                    val slot = if (index == fields.size - 1) {
                        max(0.0, bottom - y)
                    } else {
                        max(0.0, (innerH * field.slotWeight / totalWeight).roundHalfAwayFromZero())
                    }
                    val fontCap = min(options.maxFontSize, slot * field.fontScale)
                    startFonts.add(max(minFont, floor(fontCap)))
                    frames.add(LabelRect(margin, y, textWidth, slot))
                    y += slot
                }

                val placedLines = arrayOfNulls<PlacedLabelText>(fields.size)
                var materialFontSize: Double? = null
                val materialIndex = fields.indexOfFirst { it.kind == LabelFieldKind.MATERIAL }
                if (materialIndex >= 0) {
                    val field = fields[materialIndex]
                    val placed = fitted(field.text, field.weight, startFonts[materialIndex], minFont, textWidth, measure)
                    materialFontSize = placed.fontSize
                    placedLines[materialIndex] = PlacedLabelText(placed.text, field.bold, placed.fontSize, frames[materialIndex], placed.wasTruncated, field.weight)
                }
                for ((index, field) in fields.withIndex()) {
                    if (placedLines[index] != null) continue
                    var startFont = startFonts[index]
                    if (materialFontSize != null) {
                        startFont = when (field.kind) {
                            LabelFieldKind.BRAND -> min(startFont, max(minFont, materialFontSize - 1))
                            LabelFieldKind.COLOR, LabelFieldKind.SPOOL_ID -> min(startFont, max(minFont, materialFontSize))
                            LabelFieldKind.MATERIAL -> startFont
                        }
                    }
                    val placed = fitted(field.text, field.weight, startFont, minFont, textWidth, measure)
                    placedLines[index] = PlacedLabelText(placed.text, field.bold, placed.fontSize, frames[index], placed.wasTruncated, field.weight)
                }
                lines.addAll(placedLines.filterNotNull())
            }
            return SpoolLabelLayout(size.canvasWidthPx, size.canvasHeightPx, lines, qrFrame, qrOmittedReason)
        }

        /**
         * The layout without a QR code: brand logo (or brand text) at the top right, the spool number (when
         * switched on) at the top left, then a large bold material line and the colour name below.
         */
        private fun headerLayout(
            content: SpoolLabelContent,
            size: LabelSize,
            options: SpoolLabelOptions,
            margin: Double,
            measure: LabelTextMeasurer,
            qrOmittedReason: String?,
        ): SpoolLabelLayout {
            val canvasW = size.canvasWidthPx.toDouble()
            val canvasH = size.canvasHeightPx.toDouble()
            val innerW = canvasW - 2 * margin
            val innerH = canvasH - 2 * margin
            val headerH = (innerH * HEADER_HEIGHT_FRACTION).roundHalfAwayFromZero()
            val brandBoxW = floor(innerW * HEADER_BRAND_WIDTH_FRACTION)
            val right = canvasW - margin
            val minFont = options.minFontSize
            val headerFont = min(options.maxFontSize, floor(headerH * 0.75))

            val lines = ArrayList<PlacedLabelText>()
            var logoFrame: LabelRect? = null
            var usedRight = 0.0
            var brandLine: PlacedLabelText? = null

            val brand = content.brand.trim()
            if (brand.isNotEmpty()) {
                val aspect = options.brandLogoAspectRatio
                if (aspect != null && aspect.isFinite() && aspect > 0 && headerH >= 1 && brandBoxW >= 1) {
                    var logoH = headerH
                    var logoW = (logoH * aspect).roundHalfAwayFromZero()
                    if (logoW > brandBoxW) {
                        logoW = brandBoxW
                        logoH = (logoW / aspect).roundHalfAwayFromZero()
                    }
                    logoW = max(1.0, logoW)
                    logoH = max(1.0, min(headerH, logoH))
                    val y = margin + floor((headerH - logoH) / 2)
                    logoFrame = LabelRect(right - logoW, y, logoW, logoH)
                    usedRight = logoW
                } else {
                    val fontMin = min(minFont, headerFont)
                    val placed = fitted(brand, LabelFontWeight.SEMIBOLD, headerFont, fontMin, brandBoxW, measure)
                    val width = min(brandBoxW, measure.measure(placed.text, placed.fontSize, LabelFontWeight.SEMIBOLD))
                    brandLine = PlacedLabelText(placed.text, true, placed.fontSize, LabelRect(right - width, margin, width, headerH), placed.wasTruncated, LabelFontWeight.SEMIBOLD)
                    usedRight = width
                }
            }

            // Top left: the spool number when it is switched on, otherwise nothing.
            var cornerText = ""
            if (options.showSpoolId && content.spoolId != null) {
                val number = content.spoolId.trim().dropWhile { it == '#' }.trim()
                if (number.isNotEmpty()) cornerText = "#$number"
            }
            val cornerW = innerW - usedRight - (if (usedRight > 0) margin else 0.0)
            val cornerMin = min(minFont, headerFont)
            if (cornerText.isNotEmpty() && cornerW >= cornerMin * 2) {
                val placed = fitted(cornerText, LabelFontWeight.SEMIBOLD, headerFont, cornerMin, cornerW, measure)
                if (placed.text.isNotEmpty()) {
                    lines.add(PlacedLabelText(placed.text, true, placed.fontSize, LabelRect(margin, margin, cornerW, headerH), placed.wasTruncated, LabelFontWeight.SEMIBOLD))
                }
            }
            brandLine?.let { lines.add(it) }

            // Body: material (bold) and colour name (regular). One of them alone takes the whole body.
            val body = ArrayList<LabelField>()
            val material = content.materialLine.trim()
            if (material.isNotEmpty()) body.add(LabelField(LabelFieldKind.MATERIAL, material, true, LabelFontWeight.BOLD))
            val color = content.colorName.trim()
            if (color.isNotEmpty()) body.add(LabelField(LabelFieldKind.COLOR, color, false, LabelFontWeight.REGULAR))

            val bodyH = innerH - headerH
            var y = margin + headerH
            var materialFontSize: Double? = null
            for ((index, field) in body.withIndex()) {
                val materialSlot = (bodyH * HEADER_MATERIAL_FRACTION).roundHalfAwayFromZero()
                val slot = if (body.size == 1) bodyH else if (index == 0) materialSlot else bodyH - materialSlot
                var start = max(minFont, min(options.maxFontSize, floor(slot * 0.9)))
                val leadFont = materialFontSize
                if (field.kind == LabelFieldKind.COLOR && leadFont != null) start = min(start, max(minFont, leadFont))
                val placed = fitted(field.text, field.weight, start, minFont, innerW, measure)
                if (field.kind == LabelFieldKind.MATERIAL) materialFontSize = placed.fontSize
                lines.add(PlacedLabelText(placed.text, field.bold, placed.fontSize, LabelRect(margin, y, innerW, slot), placed.wasTruncated, field.weight))
                y += slot
            }

            return SpoolLabelLayout(size.canvasWidthPx, size.canvasHeightPx, lines, null, qrOmittedReason, logoFrame)
        }

        private class Fitted(val text: String, val fontSize: Double, val wasTruncated: Boolean)

        /** Shrinks [text] one pixel at a time from [start] until it fits, then truncates it. */
        private fun fitted(text: String, weight: LabelFontWeight, start: Double, minFont: Double, maxWidth: Double, measure: LabelTextMeasurer): Fitted {
            var fontSize = max(minFont, start)
            while (fontSize > minFont && measure.measure(text, fontSize, weight) > maxWidth) {
                fontSize = max(minFont, fontSize - 1)
            }
            if (measure.measure(text, fontSize, weight) > maxWidth) {
                return Fitted(truncate(text, fontSize, weight, maxWidth, measure), fontSize, true)
            }
            return Fitted(text, fontSize, false)
        }

        private fun textFields(content: SpoolLabelContent, options: SpoolLabelOptions): List<LabelField> {
            val fields = ArrayList<LabelField>()
            content.brand.trim().takeIf { it.isNotEmpty() }
                ?.let { fields.add(LabelField(LabelFieldKind.BRAND, it, true, LabelFontWeight.SEMIBOLD, slotWeight = 0.27, fontScale = 0.80)) }
            content.materialLine.trim().takeIf { it.isNotEmpty() }
                ?.let { fields.add(LabelField(LabelFieldKind.MATERIAL, it, true, LabelFontWeight.BOLD, slotWeight = 0.39, fontScale = 0.78)) }
            content.colorName.trim().takeIf { it.isNotEmpty() }
                ?.let { fields.add(LabelField(LabelFieldKind.COLOR, it, false, LabelFontWeight.REGULAR, slotWeight = 0.34, fontScale = 0.68)) }
            if (options.showSpoolId && content.spoolId != null) {
                // Drop any leading "#" the caller already added, so the label never shows "##".
                val number = content.spoolId.trim().dropWhile { it == '#' }.trim()
                if (number.isNotEmpty()) fields.add(LabelField(LabelFieldKind.SPOOL_ID, "#$number", true, LabelFontWeight.SEMIBOLD, slotWeight = 0.24, fontScale = 0.75))
            }
            return fields
        }

        /** Shortens [text] to fit [maxWidth], dropping whole characters from the end and adding "…". */
        private fun truncate(text: String, fontSize: Double, weight: LabelFontWeight, maxWidth: Double, measure: LabelTextMeasurer): String {
            val ellipsis = "\u2026"
            val codePoints = text.codePoints().toArray()
            var keep = codePoints.size
            while (keep > 0) {
                val prefix = String(codePoints, 0, keep).trim()
                val candidate = prefix + ellipsis
                if (measure.measure(candidate, fontSize, weight) <= maxWidth) return candidate
                keep -= 1
            }
            return if (measure.measure(ellipsis, fontSize, weight) <= maxWidth) ellipsis else ""
        }

        /** Swift's `.rounded()` (half away from zero), not Kotlin's banker's rounding. */
        private fun Double.roundHalfAwayFromZero(): Double = if (this < 0) -floor(-this + 0.5) else floor(this + 0.5)

        private enum class LabelFieldKind { BRAND, MATERIAL, COLOR, SPOOL_ID }

        private class LabelField(
            val kind: LabelFieldKind,
            val text: String,
            val bold: Boolean,
            val weight: LabelFontWeight,
            val slotWeight: Double = 0.0,
            val fontScale: Double = 0.0,
        )
    }
}

/** The key a brand's saved label logo is stored under, so "Bambu Lab", "BambuLab" and "bambu-lab" share one logo. */
object BrandLogoKey {
    /** Longest key, in characters; it is also a file name. */
    const val MAX_LENGTH = 64

    /** Lowercased, accents removed, only letters and digits kept. Null for a brand with none. */
    fun make(brand: String): String? {
        val folded = java.text.Normalizer.normalize(brand, java.text.Normalizer.Form.NFKD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .lowercase()
        val key = StringBuilder()
        for (ch in folded) {
            if (ch.isLetterOrDigit()) {
                key.append(ch)
                if (key.length >= MAX_LENGTH) break
            }
        }
        return key.toString().ifEmpty { null }
    }
}
