package com.victormanuel.nozzlecast.core.model

import java.time.Duration
import java.time.Instant
import java.util.Locale

enum class PrintVerdict(val rawValue: String) {
    GOOD("good"),
    REJECT("reject"),
    ;

    companion object {
        fun fromRaw(raw: String?): PrintVerdict? =
            entries.firstOrNull { it.rawValue.equals(raw, ignoreCase = true) }
    }
}

data class QueuedPrint(
    val id: String,
    val bambuddyId: Int,
    val name: String,
    val printerId: String? = null,
    val destination: String,
    val status: Status,
    val position: Int,
    val isStaged: Boolean,
    val scheduledAt: Instant? = null,
    val waitingReason: String? = null,
    val estimatedDurationSeconds: Long? = null,
    val filamentGrams: Double? = null,
    val filamentType: String? = null,
    val filamentColorHex: String? = null,
    val thumbnail: Thumbnail? = null,
) {
    enum class Status {
        PENDING,
        PRINTING,
    }

    sealed interface Thumbnail {
        data class Archive(val id: Int) : Thumbnail
        data class LibraryFile(val id: Int) : Thumbnail
    }

    val waitsForShortFilament: Boolean
        get() = status == Status.PENDING && !isStaged && isShortFilamentWait(waitingReason)

    companion object {
        private val SHORT_FILAMENT_REGEX = Regex(
            """\(needs more filament\)|\(\d+ g left, needs \d+ g\)|\(needs \d+ g\)""",
        )

        fun isShortFilamentWait(reason: String?): Boolean {
            if (reason.isNullOrEmpty()) return false
            return reason.split(" | ").any { part ->
                part.contains("Waiting for filament: ") && SHORT_FILAMENT_REGEX.containsMatchIn(part)
            }
        }
    }
}

/** A queue job of any status, as History opens it from "Queue job #N". Unlike [QueuedPrint] it includes finished jobs. */
data class QueueJob(
    val id: Int,
    val name: String,
    val destination: String,
    val status: Status,
    val label: String? = null,
    val createdBy: String? = null,
    val startedAt: Instant? = null,
    val finishedAt: Instant? = null,
    val errorMessage: String? = null,
    val durationSeconds: Long? = null,
    val filamentGrams: Double? = null,
    val filamentType: String? = null,
    val filamentColorHex: String? = null,
    val thumbnail: QueuedPrint.Thumbnail? = null,
) {
    sealed interface Status {
        data object Pending : Status
        data object Printing : Status
        data object Completed : Status
        data object Failed : Status
        data object Skipped : Status
        data object Cancelled : Status
        data class Other(val raw: String) : Status

        companion object {
            fun parse(raw: String): Status = when (raw.lowercase(Locale.ROOT)) {
                "pending" -> Pending
                "printing" -> Printing
                "completed" -> Completed
                "failed" -> Failed
                "skipped" -> Skipped
                "cancelled", "canceled" -> Cancelled
                else -> Other(raw)
            }
        }
    }
}

/** What opening a queue job found. A job deleted from the queue, or one the caller may not see, is a normal outcome. */
sealed interface QueueJobLookup {
    data class Found(val job: QueueJob) : QueueJobLookup
    data object Gone : QueueJobLookup
    data class Failed(val message: String) : QueueJobLookup
}

data class PrintRecord(
    val id: String,
    val logId: Int,
    val archiveId: Int? = null,
    val name: String,
    val printerId: String? = null,
    val printerName: String? = null,
    val outcome: Outcome,
    val startedAt: Instant? = null,
    val finishedAt: Instant? = null,
    val durationSeconds: Long? = null,
    val filamentGrams: Double? = null,
    val filamentType: String? = null,
    val filamentColorHex: String? = null,
    val cost: Double? = null,
    val failureReason: String? = null,
    val verdict: PrintVerdict? = null,
    val acceptsVerdict: Boolean = false,
    /** The queue job that started this print (Bambuddy 1.4.1+); null when not queued or not reported. */
    val queueJobId: Int? = null,
    /** This run has an archived timelapse video on the server (and an archive to fetch it from). */
    val hasTimelapse: Boolean = false,
    /** 1-indexed plate inside a multi-plate 3MF, for reprints. */
    val plateId: Int? = null,
) {
    sealed interface Outcome {
        data object Completed : Outcome
        data object Failed : Outcome
        data object Cancelled : Outcome
        data class Other(val raw: String) : Outcome

        companion object {
            fun parse(raw: String): Outcome = when (raw.lowercase(Locale.ROOT)) {
                "completed", "finished", "success" -> Completed
                "failed", "error" -> Failed
                "cancelled", "canceled", "aborted", "stopped" -> Cancelled
                else -> Other(raw)
            }
        }
    }

    fun isAwaitingVerdict(now: Instant = Instant.now()): Boolean {
        if (!acceptsVerdict || verdict != null) return false
        val finished = finishedAt ?: return false
        return Duration.between(finished, now) < VERDICT_PROMPT_WINDOW
    }

    companion object {
        val VERDICT_PROMPT_WINDOW: Duration = Duration.ofDays(7)

        /**
         * Marks which completed records can accept a user verdict.
         * Before Bambuddy 1.3.0 (`eachPrint = false`), verdicts lived on the archive and applied
         * only to the archive's latest run (and only if that run completed). From 1.3.0
         * (`eachPrint = true`), every completed print with an archive id carries its own verdict.
         */
        fun markingVerdictEligibility(
            records: List<PrintRecord>,
            eachPrint: Boolean = false,
        ): List<PrintRecord> {
            val seenArchives = mutableSetOf<Int>()
            return records.map { record ->
                val archiveId = record.archiveId
                if (archiveId == null) {
                    record.copy(acceptsVerdict = false)
                } else {
                    val isLatestRun = seenArchives.add(archiveId)
                    val eligible = (eachPrint || isLatestRun) && record.outcome == Outcome.Completed
                    record.copy(acceptsVerdict = eligible)
                }
            }
        }
    }
}

/**
 * Whether Bambuddy's reported `remaining_time` is trustworthy as an estimated finish time.
 * Mirrors `RemainingTimeTrust` in iOS and `isRemainingTimeTrustworthy` in `nozzlecast-relay`.
 */
object RemainingTimeTrust {
    const val MINIMUM_TRUSTED_MINUTES: Double = 0.5
    const val NEAR_COMPLETION_PROGRESS: Double = 0.95

    fun isTrustworthy(remainingMinutes: Double, progress: Double?): Boolean {
        if (remainingMinutes >= MINIMUM_TRUSTED_MINUTES) return true
        return progress != null && progress >= NEAR_COMPLETION_PROGRESS
    }
}

/**
 * Canonical matching key for a printer across app, notification, and relay boundaries.
 */
object PrinterIdNormalizer {
    fun normalizedId(printerName: String): String =
        buildString(printerName.length) {
            for (ch in printerName.lowercase(Locale.ROOT)) {
                if (ch.isLetterOrDigit()) append(ch)
            }
        }
}
