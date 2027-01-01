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

    /** Label length for continuous tape on the server's Brother QL, in mm. */
    var serverLengthMm: Double
        get() = prefs.getFloat("server_length", 62f).toDouble()
        set(v) = prefs.edit().putFloat("server_length", v.toFloat()).apply()

    /** `niimbot`, `katasymbol` or `server`. */
    var kind: String
        get() = prefs.getString("kind", "niimbot") ?: "niimbot"
        set(v) = prefs.edit().putString("kind", v).apply()

    var katasymbolAddress: String?
        get() = prefs.getString("kata_address", null)
        set(v) = prefs.edit().putString("kata_address", v).apply()

    var katasymbolName: String?
        get() = prefs.getString("kata_name", null)
        set(v) = prefs.edit().putString("kata_name", v).apply()

    var katasymbolSizeIndex: Int
        get() = prefs.getInt("kata_size", 1)
        set(v) = prefs.edit().putInt("kata_size", v).apply()

    /** KATASYMBOL print density 1 to 7. */
    var katasymbolDensity: Int
        get() = prefs.getInt("kata_density", 4).coerceIn(1, 7)
        set(v) = prefs.edit().putInt("kata_density", v.coerceIn(1, 7)).apply()
}
