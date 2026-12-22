package com.victormanuel.nozzlecast.core.katasymbol

/**
 * Pure helpers for the Bluetooth LE transport in the app module. The service table follows `ble.ts` in
 * the reference web driver khromov/supvan-katasymbol-printer-web-ui (MIT), which follows the Supvan
 * Android apps' BLEUtils.
 */
object KatasymbolBle {
    /** [service], [write] and [notify] are full UUIDs or the 16-bit short forms. */
    data class Service(val service: String, val write: String, val notify: String)

    /**
     * The vendor services the Supvan apps know, in the order they are tried. The T50/T80 and E10 use the
     * first, the E12 the last (FEE7: one characteristic, FEC1, that notifies and takes writes). Which one
     * an E11 offers is unconfirmed. FEE7 is a common generic service, so it goes last.
     */
    val services: List<Service> = listOf(
        Service("0000E0FF-3C17-D293-8E48-14FE2E4DA212", "FFE9", "FFE1"),
        Service("A002", "C302", "C305"),
        Service("FF00", "FF02", "FF01"),
        Service("18F0", "2AF1", "2AF0"),
        Service("FEE7", "FEC1", "FEC1"),
    )

    /** Standard services that never carry print data (generic access, device information, battery...). */
    val ignoredServices: Set<String> = setOf("1800", "1801", "180A", "180F")

    /** Bluetooth names start with `T0` (for example `T0138A…`). */
    val namePrefixes: List<String> = listOf("T0")

    /** Whether an advertised name looks like a KATASYMBOL / Supvan label printer. */
    fun looksLikeKatasymbol(name: String?): Boolean {
        val n = name?.trim()?.uppercase().orEmpty()
        if (n.isEmpty()) return false
        if (n.contains("KATASYMBOL") || n.contains("SUPVAN")) return true
        return namePrefixes.any { n.startsWith(it) }
    }

    /** Expands a 16-bit UUID to the Bluetooth base UUID; full UUIDs are returned upper-cased. */
    fun fullUuid(short: String): String {
        val s = short.uppercase()
        return if (s.length == 4) "0000$s-0000-1000-8000-00805F9B34FB" else s
    }
}
