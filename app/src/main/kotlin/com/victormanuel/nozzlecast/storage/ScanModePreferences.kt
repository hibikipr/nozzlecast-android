package com.victormanuel.nozzlecast.storage

import android.content.Context

/**
 * Remembers which way of adding a spool (barcode, label, NFC, manual) the user picked last, so
 * the Scan screen reopens on it. Stored as an opaque key; the Scan screen owns the mapping.
 */
class ScanModePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The last picked mode's key, or `null` if the user has never picked one. */
    val lastMode: String?
        get() = prefs.getString(STORAGE_KEY, null)

    fun setLastMode(value: String) {
        prefs.edit().putString(STORAGE_KEY, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "nozzlecast_prefs"
        private const val STORAGE_KEY = "scan_last_mode"
    }
}
