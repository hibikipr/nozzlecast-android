package com.victormanuel.nozzlecast.core.network

/** A downloaded timelapse video; the extension is sniffed from the file's magic bytes because the player needs it. */
class TimelapseDownload(val bytes: ByteArray, val extension: String) {
    companion object {
        fun of(bytes: ByteArray): TimelapseDownload = TimelapseDownload(bytes, sniffExtension(bytes))

        fun sniffExtension(b: ByteArray): String = when {
            b.size >= 12 && b.copyOfRange(0, 4).decodeToString() == "RIFF" && b.copyOfRange(8, 12).decodeToString() == "AVI " -> "avi"
            b.size >= 4 && b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte() -> "mkv"
            else -> "mp4"
        }
    }
}

/** The timelapse can't be shown; the message is safe to show as is. */
class TimelapseUnavailableException(message: String) : Exception(message)
