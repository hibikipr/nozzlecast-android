package com.victormanuel.nozzlecast.core.niimbot

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's SpoolLabelLayoutTests and SpoolLabelHeaderLayoutTests (same expected numbers). */
class SpoolLabelLayoutTests {
    /** Width is `characters * fontSize * 0.5`, which is simple enough to check by hand. */
    private val measure = LabelTextMeasurer { text, fontSize, _ -> text.length * fontSize * 0.5 }
    private val eps = 1e-9

    private val sample = SpoolLabelContent("Bambu Lab", "PLA Basic", "Jade White", "42")

    private fun make(content: SpoolLabelContent, size: LabelSize = LabelSize.D110_12x22, options: SpoolLabelOptions = SpoolLabelOptions()) =
        SpoolLabelLayout.make(content, size, options, measure)

    private fun assertInside(layout: SpoolLabelLayout) {
        val frames = layout.lines.map { it.frame } + listOfNotNull(layout.qrFrame, layout.logoFrame)
        for (f in frames) {
            assertTrue(f.x >= -eps && f.y >= -eps)
            assertTrue(f.x + f.width <= layout.canvasWidth + eps)
            assertTrue(f.y + f.height <= layout.canvasHeight + eps)
        }
    }

    @Test
    fun `preset canvas sizes`() {
        assertEquals(176, LabelSize.D110_12x22.canvasWidthPx)
        assertEquals(96, LabelSize.D110_12x22.canvasHeightPx)
        assertEquals("12 x 22 mm", LabelSize.D110_12x22.displayName)
        assertEquals(400, LabelSize.D110_12x50.canvasWidthPx)
    }

    @Test
    fun `three lines get weighted slots and do not overlap`() {
        val layout = make(SpoolLabelContent("Bambu", "PLA Basic", "Black"))
        assertEquals(listOf("Bambu", "PLA Basic", "Black"), layout.lines.map { it.text })
        assertEquals(listOf(true, true, false), layout.lines.map { it.bold })
        assertEquals(listOf(LabelFontWeight.SEMIBOLD, LabelFontWeight.BOLD, LabelFontWeight.REGULAR), layout.lines.map { it.weight })
        // Inner height is 96 - 2 * 4 = 88, split proportionally: brand 24, material 34, colour 30.
        assertEquals(listOf(24.0, 34.0, 30.0), layout.lines.map { it.frame.height })
        for (line in layout.lines) {
            assertEquals(4.0, line.frame.x, eps)
            assertEquals(168.0, line.frame.width, eps)
            assertFalse(line.wasTruncated)
        }
        // Starting fonts: brand floor(24 * 0.80) = 19, material floor(34 * 0.78) = 26, colour floor(30 * 0.68) = 20.
        assertEquals(listOf(19.0, 26.0, 20.0), layout.lines.map { it.fontSize })
        assertEquals(4.0, layout.lines[0].frame.y, eps)
        assertEquals(92.0, layout.lines[2].frame.y + layout.lines[2].frame.height, eps)
    }

    @Test
    fun `a long material caps the brand and colour font sizes`() {
        val options = SpoolLabelOptions(includeQr = true, qrPayload = "nozzlecast://spool/42")
        val layout = make(SpoolLabelContent("Bambu Lab", "Support for PLA", "Clear"), LabelSize.D110_12x22, options)
        val (brand, material, color) = layout.lines
        assertTrue(material.fontSize < 26)
        if (material.fontSize > options.minFontSize) {
            assertTrue(brand.fontSize < material.fontSize)
        } else {
            assertEquals(options.minFontSize, brand.fontSize, eps)
        }
        assertTrue(color.fontSize <= material.fontSize)
        assertInside(layout)
    }

    @Test
    fun `two lines split the height by weight and material leads`() {
        val layout = make(SpoolLabelContent("Bambu", "PLA Basic", ""))
        assertEquals(listOf(LabelFontWeight.SEMIBOLD, LabelFontWeight.BOLD), layout.lines.map { it.weight })
        assertEquals(36.0, layout.lines[0].frame.height, eps)
        assertEquals(52.0, layout.lines[1].frame.height, eps)
    }

    @Test
    fun `long text shrinks then truncates with an ellipsis`() {
        val fits = make(SpoolLabelContent("Long Brand Name Here", "PLA Basic", "Black")).lines[0]
        assertEquals(16.0, fits.fontSize, eps)
        assertFalse(fits.wasTruncated)

        val longBrand = "Supercalifragilistic".repeat(3)
        val brand = make(SpoolLabelContent(longBrand, "PLA Basic", "Black")).lines[0]
        assertTrue(brand.wasTruncated)
        assertEquals(12.0, brand.fontSize, eps)
        assertTrue(brand.text.endsWith("\u2026"))
        assertTrue(measure.measure(brand.text, brand.fontSize, brand.weight) <= brand.frame.width + eps)
    }

    @Test
    fun `qr takes a square on the right and narrows the text`() {
        val options = SpoolLabelOptions(includeQr = true, qrPayload = "nozzlecast://spool/bb-42")
        val layout = make(sample, LabelSize.D110_12x40, options)
        val qr = assertNotNull(layout.qrFrame)
        assertEquals(qr.width, qr.height, eps)
        assertTrue(layout.lines.all { it.frame.x + it.frame.width <= qr.x + eps })
        assertInside(layout)
    }

    @Test
    fun `a qr that does not fit is left off with a reason`() {
        val layout = make(sample, LabelSize.D110_12x22, SpoolLabelOptions(includeQr = true, qrPayload = "x".repeat(250)))
        assertNull(layout.qrFrame)
        assertNotNull(layout.qrOmittedReason)
    }

    @Test
    fun `logo sits top right at full header height`() {
        val layout = make(sample, options = SpoolLabelOptions(brandHeader = true, brandLogoAspectRatio = 3.5))
        assertEquals(LabelRect(88.0, 4.0, 84.0, 24.0), layout.logoFrame)
        assertNull(layout.qrFrame)
        assertEquals(listOf("PLA Basic", "Jade White"), layout.lines.map { it.text })
        assertInside(layout)
    }

    @Test
    fun `header layout puts the spool number top left and never a location`() {
        val layout = make(sample, options = SpoolLabelOptions(showSpoolId = true, brandHeader = true))
        assertEquals(listOf("#42", "Bambu Lab", "PLA Basic", "Jade White"), layout.lines.map { it.text })
        val corner = layout.lines[0]
        assertEquals(4.0, corner.frame.x, eps)
        assertInside(layout)
        val hashed = make(sample.copy(spoolId = "##7"), options = SpoolLabelOptions(showSpoolId = true))
        assertTrue(hashed.lines.any { it.text == "#7" })
    }

    @Test
    fun `empty content gives no lines and every size stays on the canvas`() {
        assertTrue(make(SpoolLabelContent()).lines.isEmpty())
        for (size in LabelSize.ALL_D110) {
            assertInside(make(sample, size, SpoolLabelOptions(brandHeader = true, showSpoolId = true)))
            assertInside(make(sample, size, SpoolLabelOptions(includeQr = true, qrPayload = "nozzlecast://spool/bb-42")))
        }
    }

    @Test
    fun `brand key ignores case spacing punctuation and accents`() {
        assertEquals("bambulab", BrandLogoKey.make("Bambu Lab"))
        assertEquals("bambulab", BrandLogoKey.make("bambu-lab"))
        assertEquals("cafe", BrandLogoKey.make("Café!"))
        assertNull(BrandLogoKey.make("---"))
    }
}
