package com.victormanuel.nozzlecast.ui

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.notifications.TestNozzleCastApplication
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestNozzleCastApplication::class)
class LocalizationTests {
    private val supportedLocales: List<Locale> = listOf(
        Locale.forLanguageTag("de"),
        Locale.forLanguageTag("en"),
        Locale.forLanguageTag("es"),
        Locale.forLanguageTag("fr"),
        Locale.forLanguageTag("it"),
        Locale.forLanguageTag("ja"),
        Locale.forLanguageTag("ko"),
        Locale.forLanguageTag("nl"),
        Locale.forLanguageTag("pl"),
        Locale.forLanguageTag("pt-BR"),
        Locale.forLanguageTag("ru"),
        Locale.forLanguageTag("sv"),
        Locale.forLanguageTag("tr"),
        Locale.forLanguageTag("uk"),
        Locale.forLanguageTag("zh-Hans"),
        Locale.forLanguageTag("zh-Hant"),
    )

    private fun localizedContext(locale: Locale): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
        }
        return base.createConfigurationContext(config)
    }

    @Test
    fun `all 16 locales load non-empty translated resources and format without error`() {
        val enCtx = localizedContext(Locale.forLanguageTag("en"))
        val enSettingsTitle = enCtx.getString(R.string.settings_title)
        val enEncryptedDelivery = enCtx.getString(R.string.settings_delivery_unifiedpush_encrypted, "ntfy")
        val enCardLayout = enCtx.getString(R.string.monitor_card_layout)
        val enHero = enCtx.getString(R.string.card_layout_hero)
        val enArchivedUndo = enCtx.getString(R.string.inventory_archived_undo_message, "Matte Black", "PLA")
        val enSearchEmpty = enCtx.getString(R.string.inventory_empty_search, "PLA")

        for (locale in supportedLocales) {
            val ctx = localizedContext(locale)
            val navMonitor = ctx.getString(R.string.nav_monitor)
            val settingsTitle = ctx.getString(R.string.settings_title)
            val encryptedDelivery = ctx.getString(R.string.settings_delivery_unifiedpush_encrypted, "ntfy")
            val layerProgress = ctx.getString(R.string.notification_layer_progress, 12, 48)
            val printHours = ctx.getString(R.string.detail_print_hours, 125.0)
            val alertsPlural = ctx.resources.getQuantityString(R.plurals.notification_more_alerts_body, 3, 3)
            val cardLayoutTitle = ctx.getString(R.string.monitor_card_layout)
            val heroTitle = ctx.getString(R.string.card_layout_hero)
            val etaLeft = ctx.getString(R.string.monitor_eta_left, "12m")
            val archivedUndo = ctx.getString(R.string.inventory_archived_undo_message, "Matte Black", "PLA")
            val searchEmpty = ctx.getString(R.string.inventory_empty_search, "PETG")
            val clearSearchCd = ctx.getString(R.string.inventory_clear_search_cd)
            val searchPlaceholder = ctx.getString(R.string.inventory_search_placeholder)

            assertFalse("nav_monitor blank for $locale", navMonitor.isBlank())
            assertFalse("settings_title blank for $locale", settingsTitle.isBlank())
            assertFalse("cardLayoutTitle blank for $locale", cardLayoutTitle.isBlank())
            assertFalse("heroTitle blank for $locale", heroTitle.isBlank())
            assertFalse("clearSearchCd blank for $locale", clearSearchCd.isBlank())
            assertFalse("searchPlaceholder blank for $locale", searchPlaceholder.isBlank())
            assertTrue("etaLeft missing duration for $locale", etaLeft.contains("12m"))
            assertTrue("archivedUndo missing tokens for $locale", archivedUndo.contains("Matte Black") && archivedUndo.contains("PLA"))
            assertTrue("searchEmpty missing query for $locale", searchEmpty.contains("PETG"))
            assertTrue("encrypted delivery should mention UnifiedPush and ntfy for $locale", encryptedDelivery.contains("UnifiedPush") && encryptedDelivery.contains("ntfy"))
            assertTrue("layerProgress missing numbers for $locale", layerProgress.contains("12") && layerProgress.contains("48"))
            assertTrue("printHours missing 125 for $locale", printHours.contains("125"))
            assertTrue("alertsPlural missing 3 for $locale", alertsPlural.contains("3"))

            if (locale.language != "en") {
                assertNotEquals("settings_title untranslated for $locale", enSettingsTitle, settingsTitle)
                assertNotEquals("encryptedDelivery untranslated for $locale", enEncryptedDelivery, encryptedDelivery)
                assertNotEquals("monitor_card_layout untranslated for $locale", enCardLayout, cardLayoutTitle)
                assertNotEquals("card_layout_hero untranslated for $locale", enHero, heroTitle)
                assertNotEquals("inventory_archived_undo_message untranslated for $locale", enArchivedUndo, archivedUndo)
                assertNotEquals("inventory_empty_search untranslated for $locale", enSearchEmpty, searchEmpty)
            }
        }
    }
}
