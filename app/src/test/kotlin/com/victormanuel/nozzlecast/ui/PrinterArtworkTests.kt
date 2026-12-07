package com.victormanuel.nozzlecast.ui

import android.app.Application
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.victormanuel.nozzlecast.core.model.MockData
import com.victormanuel.nozzlecast.core.model.PrinterArtCatalog
import com.victormanuel.nozzlecast.core.model.PrinterArtGeometry
import com.victormanuel.nozzlecast.ui.components.PrinterArtBackdrop
import com.victormanuel.nozzlecast.ui.components.PrinterArtworkResources
import com.victormanuel.nozzlecast.ui.theme.NCColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PrinterArtworkTests {
    @Test
    fun `all 16 printer drawables exist and decode at 640x640`() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        for (assetName in PrinterArtCatalog.ALL_ASSET_NAMES) {
            val resId = PrinterArtworkResources.drawableRes(assetName)
            assertNotNull("Expected drawable resource for $assetName", resId)
            val bitmap = BitmapFactory.decodeResource(app.resources, resId!!)
            assertNotNull("Failed to decode drawable for $assetName", bitmap)
            assertEquals("Width mismatch for $assetName", 640, bitmap.width)
            assertEquals("Height mismatch for $assetName", 640, bitmap.height)
        }

        assertNull(PrinterArtworkResources.drawableRes(null))
        assertNull(PrinterArtworkResources.drawableRes("PrinterUnknown"))
    }

    @Test
    fun `backdrop colors match dark and light body contrast rules`() {
        assertEquals(PrinterArtBackdrop.LightBackdrop, PrinterArtBackdrop.colorFor("PrinterH2C"))
        assertEquals(PrinterArtBackdrop.LightBackdrop, PrinterArtBackdrop.colorFor("PrinterH3C"))
        assertEquals(PrinterArtBackdrop.LightBackdrop, PrinterArtBackdrop.colorFor("PrinterP3C"))
        assertEquals(PrinterArtBackdrop.LightBackdrop, PrinterArtBackdrop.colorFor("PrinterX1E"))
        assertEquals(PrinterArtBackdrop.DarkBackdrop, PrinterArtBackdrop.colorFor("PrinterX1C"))
        assertEquals(PrinterArtBackdrop.DarkBackdrop, PrinterArtBackdrop.colorFor("PrinterP1S"))
        assertEquals(PrinterArtBackdrop.DarkBackdrop, PrinterArtBackdrop.colorFor("PrinterA1"))
        assertEquals(NCColor.PrinterWell, PrinterArtBackdrop.colorFor(null))
        assertEquals(NCColor.PrinterWell, PrinterArtBackdrop.colorFor("PrinterUnknown"))
    }

    @Test
    fun `all demo printers resolve to drawable resources and art geometry`() {
        for (printer in MockData.makePrinters()) {
            assertNotNull("Missing assetName for ${printer.name}", printer.imageAssetName)
            assertNotNull(
                "Missing drawable for ${printer.name}",
                PrinterArtworkResources.drawableRes(printer.imageAssetName),
            )
            assertNotNull(
                "Missing geometry for ${printer.name}",
                PrinterArtGeometry.forAsset(printer.imageAssetName),
            )
        }
    }
}
