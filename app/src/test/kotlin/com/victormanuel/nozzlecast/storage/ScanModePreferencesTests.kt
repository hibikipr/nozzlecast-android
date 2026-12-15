package com.victormanuel.nozzlecast.storage

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScanModePreferencesTests {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("nozzlecast_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `last mode is unset by default and persists across instances`() {
        val prefs = ScanModePreferences(context)
        assertNull(prefs.lastMode)

        prefs.setLastMode("NFC")
        assertEquals("NFC", prefs.lastMode)
        assertEquals("NFC", ScanModePreferences(context).lastMode)

        prefs.setLastMode("MANUAL")
        assertEquals("MANUAL", ScanModePreferences(context).lastMode)
    }
}
