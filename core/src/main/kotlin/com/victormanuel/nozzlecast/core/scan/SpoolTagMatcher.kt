package com.victormanuel.nozzlecast.core.scan

import com.victormanuel.nozzlecast.core.model.Spool
import java.util.Locale

/** Finds the inventory spool a scanned NFC tag is already linked to. */
object SpoolTagMatcher {
    /**
     * A Bambu spool carries two RFID tags with different UIDs and the same tray UUID, so either
     * identifier is a match. Active spools win over archived ones, then a tray UUID match wins
     * over a tag UID match.
     */
    fun find(spools: List<Spool>, tagUid: String?, trayUuid: String?): Spool? {
        val uid = normalize(tagUid)
        val tray = normalize(trayUuid)
        if (uid == null && tray == null) return null
        fun matchesTray(spool: Spool) = tray != null && normalize(spool.trayUuid) == tray
        fun matchesUid(spool: Spool) = uid != null && normalize(spool.tagUid) == uid
        return spools
            .filter { matchesTray(it) || matchesUid(it) }
            .minWithOrNull(compareBy<Spool>({ it.isArchived }, { !matchesTray(it) }))
    }

    /** Hex digits only, upper case; blank and all-zero identifiers (no tag) never match. */
    private fun normalize(raw: String?): String? =
        raw?.filter { it.isLetterOrDigit() }
            ?.uppercase(Locale.ROOT)
            ?.takeIf { id -> id.any { it != '0' } }
}
