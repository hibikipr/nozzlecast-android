package com.victormanuel.nozzlecast.storage

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.victormanuel.nozzlecast.core.model.PrinterCardLayout
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CardLayoutPreferencesTests {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("nozzlecast_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `default layout is HERO and changes persist across instances`() {
        val prefs = CardLayoutPreferences(context)
        assertEquals(PrinterCardLayout.HERO, prefs.layout.value)

        prefs.setLayout(PrinterCardLayout.TWIN_TILES)
        assertEquals(PrinterCardLayout.TWIN_TILES, prefs.layout.value)

        val reloaded = CardLayoutPreferences(context)
        assertEquals(PrinterCardLayout.TWIN_TILES, reloaded.layout.value)

        reloaded.setLayout(PrinterCardLayout.PICTURE_IN_PICTURE)
        assertEquals(PrinterCardLayout.PICTURE_IN_PICTURE, CardLayoutPreferences(context).layout.value)

        reloaded.setLayout(PrinterCardLayout.CLASSIC)
        assertEquals(PrinterCardLayout.CLASSIC, CardLayoutPreferences(context).layout.value)
    }
}
