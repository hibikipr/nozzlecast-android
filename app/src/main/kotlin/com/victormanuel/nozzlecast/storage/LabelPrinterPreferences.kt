package com.victormanuel.nozzlecast.storage

import android.content.Context

/** The saved label printer and the label settings. None of this is a credential, so plain preferences are fine. */
class LabelPrinterPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nozzlecast_label_printer", Context.MODE_PRIVATE)

    var printerAddress: String?
        get() = prefs.getString("address", null)
        set(v) = prefs.edit().putString("address", v).apply()

    var printerName: String?
        get() = prefs.getString("name", null)
        set(v) = prefs.edit().putString("name", v).apply()

    /** Index into [com.victormanuel.nozzlecast.core.niimbot.LabelSize.ALL_D110]. */
    var sizeIndex: Int
        get() = prefs.getInt("size", 1)
        set(v) = prefs.edit().putInt("size", v).apply()

    var includeQr: Boolean
        get() = prefs.getBoolean("qr", true)
        set(v) = prefs.edit().putBoolean("qr", v).apply()

    var showSpoolId: Boolean
        get() = prefs.getBoolean("spool_id", false)
        set(v) = prefs.edit().putBoolean("spool_id", v).apply()

    /** Print density 1 (light) to 5 (dark). */
    var density: Int
        get() = prefs.getInt("density", 3).coerceIn(1, 5)
        set(v) = prefs.edit().putInt("density", v.coerceIn(1, 5)).apply()
}
