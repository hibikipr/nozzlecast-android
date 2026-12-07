package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.ArtRect
import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.PrinterArtBackdropKind
import com.victormanuel.nozzlecast.core.model.PrinterArtCatalog
import com.victormanuel.nozzlecast.core.model.PrinterArtGeometry
import com.victormanuel.nozzlecast.core.model.PrinterArtLightRole
import com.victormanuel.nozzlecast.core.model.PrinterPose
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.isArtAnimated
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrinterArtSpecTests {
    @Test
    fun `BambuddyMapper assetName maps all 13 Bambu Lab models and rejects unknown`() {
        val expected = mapOf(
            "X1C" to "PrinterX1C",
            "Bambu Lab X1 Carbon" to "PrinterX1C",
            "x1 carbon" to "PrinterX1C",
            "X1E" to "PrinterX1E",
            "P1S" to "PrinterP1S",
            "Bambu P1P" to "PrinterP1P",
            "P2S" to "PrinterP2S",
            "P3C" to "PrinterP3C",
            "H2C" to "PrinterH2C",
            "H3C" to "PrinterH3C",
            "H2S" to "PrinterH2S",
            "H2D" to "PrinterH2D",
            "X2D" to "PrinterX2D",
            "A2L" to "PrinterA2L",
            "A1" to "PrinterA1",
            "a1" to "PrinterA1",
        )
        expected.forEach { (model, asset) ->
            assertEquals(asset, BambuddyMapper.assetName(model), "Failed for model '$model'")
        }
        assertEquals(
            PrinterArtCatalog.ALL_ASSET_NAMES.toSet() - setOf("PrinterGeneric", "PrinterCoreXY", "PrinterCartesian"),
            expected.values.toSet(),
        )
        assertEquals("PrinterA1", BambuddyMapper.assetName("A1 Mini"))
        assertEquals("PrinterGeneric", BambuddyMapper.assetName("Unknown Printer"))
    }

    @Test
    fun `non-Bambu models and providers map to the stand-in art`() {
        val cases = listOf(
            Triple("Voron 2.4", "klipper", "PrinterCoreXY"),
            Triple("Creality K2 Plus", "fluidd", "PrinterCoreXY"),
            Triple("Prusa CORE One", "prusalink", "PrinterCoreXY"),
            Triple("Elegoo Centauri Carbon", "elegoo_sdcp", "PrinterCoreXY"),
            Triple("Snapmaker U1", "mainsail", "PrinterCoreXY"),
            Triple("Creality Ender-3 V2", "klipper", "PrinterCartesian"),
            Triple("Elegoo Neptune 4 Pro", "klipper", "PrinterCartesian"),
            Triple("Prusa MK4S", "prusalink", "PrinterCartesian"),
            Triple("Prusa MINI+", "prusaconnect", "PrinterCartesian"),
            Triple("Prusa XL", "prusalink", "PrinterCartesian"),
            Triple("", "mainsail", "PrinterCoreXY"),
            Triple("", "octoprint", "PrinterCartesian"),
            Triple("", "prusalink", "PrinterCartesian"),
            Triple("", null, "PrinterGeneric"),
            Triple("Generic FDM Printer", "octoprint", "PrinterGeneric"),
            Triple("Prusa SL1S SPEED", "prusalink", "PrinterGeneric"),
            Triple("Mystery", "bambu", "PrinterGeneric"),
        )
        cases.forEach { (model, provider, asset) ->
            assertEquals(asset, BambuddyMapper.assetName(model, provider), "Failed for '$model' / $provider")
        }
    }

    @Test
    fun `every bundled model has valid geometry within 640px canvas and backdrop polarity`() {
        assertEquals(16, PrinterArtCatalog.ALL_ASSET_NAMES.size)

        val lightBackdropModels = setOf("PrinterH2C", "PrinterH3C", "PrinterP3C", "PrinterX1E", "PrinterCoreXY")
        val addedHeadModels = setOf("PrinterH3C", "PrinterP3C")
        val openFrameModels = setOf("PrinterA1", "PrinterA2L")

        for (assetName in PrinterArtCatalog.ALL_ASSET_NAMES) {
            val expectedBackdrop = if (assetName in lightBackdropModels) {
                PrinterArtBackdropKind.LIGHT
            } else {
                PrinterArtBackdropKind.DARK
            }
            assertEquals(expectedBackdrop, PrinterArtCatalog.backdropFor(assetName), assetName)

            val geom = PrinterArtGeometry.forAsset(assetName)
            assertNotNull(geom, "Missing geometry for $assetName")
            assertTrue(geom.travelStart < geom.travelEnd, "Invalid travel range for $assetName")

            if (assetName in openFrameModels) {
                assertEquals(PrinterArtGeometry.Kind.OPEN_FRAME, geom.kind, assetName)
                assertNull(geom.windowColorArgb, assetName)
                assertNull(geom.screen, assetName)
            } else {
                assertEquals(PrinterArtGeometry.Kind.ENCLOSED, geom.kind, assetName)
                assertNotNull(geom.windowColorArgb, assetName)
                assertNotNull(geom.screen, assetName)
            }

            if (assetName in addedHeadModels) {
                assertTrue(geom.heads.isEmpty(), assetName)
                assertNotNull(geom.addedHead, assetName)
                assertNotNull(geom.addedRail, assetName)
            } else {
                assertTrue(geom.heads.isNotEmpty(), assetName)
                assertNull(geom.addedHead, assetName)
                assertNull(geom.addedRail, assetName)
            }

            val allRects = buildList {
                add(geom.rail)
                add(geom.strip)
                geom.screen?.let(::add)
                addAll(geom.heads)
                geom.addedHead?.let(::add)
                geom.addedRail?.let(::add)
            }
            allRects.forEach { rect ->
                assertInCanvas(rect, assetName)
            }
        }

        assertEquals(2, PrinterArtGeometry.forAsset("PrinterH2D")?.heads?.size)
        assertNull(PrinterArtCatalog.backdropFor(null))
        assertNull(PrinterArtCatalog.backdropFor("PrinterUnknown"))
        assertNull(PrinterArtGeometry.forAsset(null))
        assertNull(PrinterArtGeometry.forAsset("PrinterUnknown"))
    }

    @Test
    fun `PrinterPose and isArtAnimated match state machine across static and animated frames`() {
        assertTrue(PrinterState.PRINTING.isArtAnimated)
        assertTrue(PrinterState.PAUSED.isArtAnimated)
        assertTrue(PrinterState.FAILED.isArtAnimated)
        assertFalse(PrinterState.IDLE.isArtAnimated)
        assertFalse(PrinterState.FINISHED.isArtAnimated)
        assertFalse(PrinterState.OFFLINE.isArtAnimated)

        val printingStatic = PrinterPose.compute(PrinterState.PRINTING, timeSeconds = 2.0, animated = false)
        assertEquals(0.5f, printingStatic.headPosition)
        assertEquals(0.6f, printingStatic.partHeight)
        assertEquals(0.6f, printingStatic.screenFill)
        assertEquals(PrinterArtLightRole.ACCENT, printingStatic.lightRole)
        assertEquals(1f, printingStatic.lightOpacity)

        val printingT0 = PrinterPose.compute(PrinterState.PRINTING, timeSeconds = 0.0, animated = true)
        val printingTMid = PrinterPose.compute(PrinterState.PRINTING, timeSeconds = 2.6, animated = true)
        assertEquals(0f, printingT0.headPosition, 1e-4f)
        assertEquals(1f, printingTMid.headPosition, 1e-4f)
        assertTrue(printingT0.partHeight in 0.08f..1f)
        assertTrue(printingT0.lightOpacity in 0.4f..1f)

        val paused = PrinterPose.compute(PrinterState.PAUSED, timeSeconds = 0.7, animated = true)
        assertEquals(0f, paused.headPosition)
        assertEquals(0.45f, paused.partHeight)
        assertEquals(PrinterArtLightRole.WARNING, paused.lightRole)
        assertEquals(0.15f, paused.screenOpacity)

        val finishedPop = PrinterPose.compute(PrinterState.FINISHED, timeSeconds = 3.2 * 0.82, animated = true)
        assertEquals(PrinterArtLightRole.ACCENT_LIGHT, finishedPop.lightRole)
        assertTrue(finishedPop.partScale > 1.07f)

        val failedShake = PrinterPose.compute(PrinterState.FAILED, timeSeconds = 0.04, animated = true)
        assertEquals(PrinterArtLightRole.ERROR, failedShake.lightRole)
        assertTrue(failedShake.shakeX > 0f)
        val failedStill = PrinterPose.compute(PrinterState.FAILED, timeSeconds = 1.0, animated = true)
        assertEquals(0f, failedStill.shakeX)

        val idle = PrinterPose.compute(PrinterState.IDLE, timeSeconds = 1.0, animated = false)
        assertEquals(0f, idle.partHeight)
        assertEquals(PrinterArtLightRole.IDLE, idle.lightRole)

        val offline = PrinterPose.compute(PrinterState.OFFLINE, timeSeconds = 1.0, animated = false)
        assertEquals(0f, offline.partHeight)
        assertEquals(0f, offline.screenFill)
        assertEquals(PrinterArtLightRole.OFFLINE, offline.lightRole)
    }

    private fun assertInCanvas(rect: ArtRect, label: String) {
        assertTrue(rect.left >= 0f && rect.top >= 0f, "$label rect origin out of canvas: $rect")
        assertTrue(rect.width > 0f && rect.height > 0f, "$label rect size non-positive: $rect")
        assertTrue(
            rect.right <= PrinterArtGeometry.CANVAS && rect.bottom <= PrinterArtGeometry.CANVAS,
            "$label rect exceeds canvas: $rect",
        )
    }
}
