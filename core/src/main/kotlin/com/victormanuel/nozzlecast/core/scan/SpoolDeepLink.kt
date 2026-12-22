package com.victormanuel.nozzlecast.core.scan

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The link a printed spool label's QR code carries (`nozzlecast://spool/<id>`), and the parser that
 * recognises it again: from the system Camera (through the manifest intent filter) or from the app's
 * own scanner, which must not send it to a filament database lookup as if it were a barcode. Same
 * format as the iOS app's `SpoolDeepLink`, so labels printed there open here.
 */
object SpoolDeepLink {
    private const val PREFIX = "nozzlecast://spool/"

    /** Alphanumerics and `-._~` stay as they are, everything else is percent-encoded. */
    fun url(spoolId: String): String {
        val encoded = URLEncoder.encode(spoolId, "UTF-8").replace("+", "%20").replace("*", "%2A")
        return PREFIX + encoded
    }

    /**
     * The spool id in a scanned payload, or null when it isn't a spool link (an EAN, an https link,
     * another `nozzlecast://` host). Scheme and host match case-insensitively; the id is the first
     * path component, percent-decoded.
     */
    fun spoolId(payload: String): String? {
        val trimmed = payload.trim()
        if (trimmed.length <= PREFIX.length || !trimmed.regionMatches(0, PREFIX, 0, PREFIX.length, ignoreCase = true)) {
            return null
        }
        val raw = trimmed.substring(PREFIX.length).takeWhile { it != '/' && it != '?' && it != '#' }
        if (raw.isEmpty()) return null
        val id = try {
            // URLDecoder would turn "+" into a space; labels encode a literal plus as %2B.
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            return null
        }
        return id.takeIf { it.isNotEmpty() }
    }

    /** The number Bambuddy shows for a spool ("bb-214" -> "214"); null for ids that don't come from Bambuddy. */
    fun displayNumber(spoolId: String): String? {
        if (!spoolId.startsWith("bb-")) return null
        val number = spoolId.removePrefix("bb-")
        return number.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() } }
    }
}
