package com.victormanuel.nozzlecast.label

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.niimbot.LabelBitmap
import com.victormanuel.nozzlecast.core.niimbot.LabelFontWeight
import com.victormanuel.nozzlecast.core.niimbot.LabelSize
import com.victormanuel.nozzlecast.core.niimbot.LabelTextMeasurer
import com.victormanuel.nozzlecast.core.niimbot.SpoolLabelContent
import com.victormanuel.nozzlecast.core.niimbot.SpoolLabelLayout
import com.victormanuel.nozzlecast.core.niimbot.SpoolLabelOptions
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink

/**
 * Draws a [SpoolLabelLayout] into a 1-bit [LabelBitmap]. One canvas pixel is one bitmap pixel, so there
 * is no screen density in play. Uses the bundled Barlow Semi Condensed fonts (SIL OFL), the same as the iOS app: Bold for the material
 * line, SemiBold for brand and spool ID, Medium for the colour name, so stems stay at least 2 px on a 203 dpi head.
 */
class SpoolLabelRenderer(context: Context) {
    private val medium: Typeface = load(context, "fonts/BarlowSemiCondensed-Medium.ttf", Typeface.DEFAULT)
    private val semiBold: Typeface = load(context, "fonts/BarlowSemiCondensed-SemiBold.ttf", Typeface.DEFAULT_BOLD)
    private val bold: Typeface = load(context, "fonts/BarlowSemiCondensed-Bold.ttf", Typeface.DEFAULT_BOLD)

    private fun paint(size: Double, weight: LabelFontWeight) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = when (weight) {
            LabelFontWeight.BOLD -> bold
            LabelFontWeight.SEMIBOLD -> semiBold
            LabelFontWeight.REGULAR -> medium
        }
        textSize = size.toFloat()
        color = Color.BLACK
    }

    val measurer = LabelTextMeasurer { text, fontSize, weight -> kotlin.math.ceil(paint(fontSize, weight).measureText(text).toDouble()) }

    fun makeLayout(content: SpoolLabelContent, size: LabelSize, options: SpoolLabelOptions): SpoolLabelLayout =
        SpoolLabelLayout.make(content, size, options, measurer)

    fun render(content: SpoolLabelContent, size: LabelSize, options: SpoolLabelOptions, threshold: Int = 124): LabelBitmap =
        render(makeLayout(content, size, options), options.qrPayload, threshold)

    fun render(layout: SpoolLabelLayout, qrPayload: String?, threshold: Int = 124): LabelBitmap {
        val w = layout.canvasWidth
        val h = layout.canvasHeight
        if (w <= 0 || h <= 0) return LabelBitmap(maxOf(0, w), maxOf(0, h))
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            for (line in layout.lines) {
                if (line.text.isEmpty()) continue
                val p = paint(line.fontSize, line.weight)
                val fm = p.fontMetrics
                val lineHeight = fm.descent - fm.ascent
                val top = Math.round(line.frame.y + (line.frame.height - lineHeight) / 2).toDouble()
                canvas.drawText(line.text, Math.round(line.frame.x).toFloat(), (top - fm.ascent).toFloat(), p)
            }
            val qr = layout.qrFrame
            if (qr != null && !qrPayload.isNullOrEmpty()) drawQr(canvas, qrPayload, qr.x, qr.y, qr.width, qr.height)
            val argb = IntArray(w * h)
            bmp.getPixels(argb, 0, w, 0, 0, w, h)
            return LabelBitmap.fromArgb(argb, w, h, threshold)
        } finally {
            bmp.recycle()
        }
    }

    private fun drawQr(canvas: Canvas, payload: String, x: Double, y: Double, fw: Double, fh: Double) {
        val matrix = try {
            QRCodeWriter().encode(
                payload, BarcodeFormat.QR_CODE, 0, 0,
                mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8"),
            )
        } catch (_: Exception) {
            return
        }
        val modules = matrix.width
        if (modules <= 0) return
        val moduleSize = (minOf(fw, fh) / modules).toInt()
        if (moduleSize < 1) return
        val drawn = modules * moduleSize
        val ox = Math.round(x + (fw - drawn) / 2).toInt()
        val oy = Math.round(y + (fh - drawn) / 2).toInt()
        val p = Paint().apply { color = Color.BLACK; isAntiAlias = false }
        for (my in 0 until modules) for (mx in 0 until modules) {
            if (matrix.get(mx, my)) {
                canvas.drawRect(
                    (ox + mx * moduleSize).toFloat(), (oy + my * moduleSize).toFloat(),
                    (ox + (mx + 1) * moduleSize).toFloat(), (oy + (my + 1) * moduleSize).toFloat(), p,
                )
            }
        }
    }

    companion object {
        private fun load(context: Context, path: String, fallback: Typeface): Typeface =
            try { Typeface.createFromAsset(context.assets, path) } catch (_: Exception) { fallback }

        /** A black-on-white preview, nearest-neighbour upscaled. */
        fun previewBitmap(bitmap: LabelBitmap, scale: Int = 3): Bitmap {
            val f = maxOf(1, scale)
            val out = Bitmap.createBitmap(maxOf(1, bitmap.width * f), maxOf(1, bitmap.height * f), Bitmap.Config.ARGB_8888)
            val row = IntArray(out.width)
            for (y in 0 until bitmap.height) {
                for (x in 0 until bitmap.width) {
                    val c = if (bitmap[x, y]) Color.BLACK else Color.WHITE
                    for (dx in 0 until f) row[x * f + dx] = c
                }
                for (dy in 0 until f) out.setPixels(row, 0, out.width, 0, y * f + dy, out.width, 1)
            }
            return out
        }

        /** The spool's storage location is deliberately not on the label. */
        fun contentFor(spool: Spool) = SpoolLabelContent(
            brand = spool.brand,
            materialLine = spool.materialWithSubtype,
            colorName = spool.colorName,
            spoolId = spool.id,
        )
    }
}
