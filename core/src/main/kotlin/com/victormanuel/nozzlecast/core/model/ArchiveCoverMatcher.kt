package com.victormanuel.nozzlecast.core.model

import java.util.Locale

/** One archived print of a printer, as the server lists it (newest first). */
data class ArchiveCoverCandidate(val id: Int, val name: String, val hasThumbnail: Boolean)

/**
 * Picks the archive whose slicer thumbnail stands in as a cover for a printer that has no 3MF
 * cover (PrintBuddy's Klipper, Prusa and other non-Bambu providers: `/printers/{id}/cover` is 404
 * there, but the server saves the slicer's thumbnail on the print's archive). Same rule as iOS.
 */
object ArchiveCoverMatcher {
    /**
     * [candidates] newest first. With a job name only an archive of that same file counts (a wrong
     * picture on a running print is worse than none); without one (an idle printer) the newest
     * archive that has a thumbnail, i.e. its last print.
     */
    fun pick(candidates: List<ArchiveCoverCandidate>, jobName: String?): Int? {
        val withThumbnail = candidates.filter { it.hasThumbnail }
        val job = normalized(jobName.orEmpty())
        if (job.isEmpty()) return withThumbnail.firstOrNull()?.id
        return withThumbnail.firstOrNull { normalized(it.name) == job }?.id
            ?: withThumbnail.firstOrNull {
                val name = normalized(it.name)
                name.length >= 4 && (name.contains(job) || job.contains(name))
            }?.id
    }

    private val SUFFIXES = listOf(".3mf", ".gcode", ".bgcode", ".gco")

    /** Lowercased, without a path or the `.gcode` / `.3mf` / `.bgcode` suffixes a file name carries. */
    internal fun normalized(name: String): String {
        var value = name.trim().lowercase(Locale.ROOT).substringAfterLast('/')
        var stripped = true
        while (stripped) {
            stripped = false
            for (suffix in SUFFIXES) {
                if (value.endsWith(suffix)) {
                    value = value.removeSuffix(suffix)
                    stripped = true
                }
            }
        }
        return value
    }
}
