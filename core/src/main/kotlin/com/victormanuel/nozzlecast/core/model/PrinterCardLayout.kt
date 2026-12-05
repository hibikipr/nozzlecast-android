package com.victormanuel.nozzlecast.core.model

/**
 * How a Monitor-tab printer card pairs the animated printer with the chamber camera snapshot or
 * sliced plate cover. Stored under [STORAGE_KEY].
 */
enum class PrinterCardLayout(val storageValue: String) {
    CLASSIC("classic"),
    TWIN_TILES("twinTiles"),
    HERO("hero"),
    PICTURE_IN_PICTURE("pictureInPicture"),
    ;

    companion object {
        const val STORAGE_KEY = "printerCardLayout"
        val DEFAULT = HERO

        fun fromStorage(raw: String?): PrinterCardLayout =
            entries.firstOrNull { it.storageValue == raw } ?: DEFAULT
    }
}
