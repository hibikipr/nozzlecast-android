package com.victormanuel.nozzlecast.core.katasymbol

import com.victormanuel.nozzlecast.core.niimbot.LabelBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// The print flow and link handling are ported from `families/e11.ts` and `families/t5080-bt.ts`
// (FrameChannel) in khromov/supvan-katasymbol-printer-web-ui (MIT), which follow the Katasymbol and SUPRINT
// Android apps. Not verified on an E11 printer: every frame goes to the debug log. Kotlin port of the iOS
// app's KatasymbolSession.swift.

/** Byte transport to the printer (the Android BLE implementation lives in the app module). */
interface KatasymbolLink {
    /** Writes bytes to the printer, cutting them into pieces the link accepts. */
    suspend fun write(bytes: ByteArray)

    /**
     * The next notification chunk, or throws [KatasymbolLinkTimeout] if none arrives within [timeoutMs].
     * A chunk may hold part of a frame or several frames.
     */
    suspend fun receive(timeoutMs: Long): ByteArray

    /** Drops notifications received but not yet read (the apps clear their input before each write). */
    suspend fun discardPending()
}

sealed class KatasymbolError(message: String) : Exception(message) {
    class Timeout(val command: Int) : KatasymbolError("The label printer didn't answer (command 0x%02X).".format(command))
    class NoAcknowledgement : KatasymbolError("The label printer didn't acknowledge the print data.")
    class MalformedReply(val command: Int) : KatasymbolError("The label printer sent a reply NozzleCast couldn't read (command 0x%02X).".format(command))
    class Busy : KatasymbolError("The label printer is busy.")
    class NotReady : KatasymbolError("The label printer stayed busy and never became ready.")
    class NotStarted : KatasymbolError("The label printer didn't start printing.")
    class Device(message: String) : KatasymbolError(message)
    class Stopped : KatasymbolError("Printing was stopped on the printer.")
    class LabelTooShort : KatasymbolError("The label is too short to print: its first and last 2 mm aren't printed.")
}

class KatasymbolPrintOptions(
    density: Int = KatasymbolE11.DEFAULT_DENSITY,
    /** Length of the label along the feed, in millimetres. Decides the margin fields for die-cut tape. */
    val lengthMm: Int,
    /** Forces the tape type instead of the one the printer reports. null: use what it reports, continuous when it doesn't say. */
    val continuousOverride: Boolean? = null,
    copies: Int = 1,
) {
    val density: Int = density.coerceIn(KatasymbolE11.DENSITY_RANGE.first, KatasymbolE11.DENSITY_RANGE.last)
    val copies: Int = maxOf(copies, 1)
}

/** What a print run learned, for the log and the UI. */
class KatasymbolPrintReport(
    val tape: KatasymbolTape?,
    val continuous: Boolean,
    val dotsPerMm: Double,
    val bufferCount: Int,
    val streamBytes: List<Int>,
    val finalStatus: KatasymbolStatus?,
)

/** Timing, kept in one place so tests can run with none. [scale] multiplies every pause. */
class KatasymbolTiming(
    val commandTimeoutMs: Long = 4_000,
    val acknowledgementTimeoutMs: Long = 40_000,
    val scale: Double = 1.0,
) {
    suspend fun sleep(seconds: Double) {
        val ms = (seconds * scale * 1000).toLong()
        if (ms > 0) delay(ms) else currentCoroutineContext().ensureActive()
    }

    companion object {
        val NONE = KatasymbolTiming(commandTimeoutMs = 500, acknowledgementTimeoutMs = 500, scale = 0.0)
    }
}

/** Runs one print job over a [KatasymbolLink]. One request in flight at a time. */
class KatasymbolSession(
    private val link: KatasymbolLink,
    private val timing: KatasymbolTiming = KatasymbolTiming(),
    private val log: (String) -> Unit = {},
) {
    private val parser = KatasymbolFrameParser()
    private val frames = ArrayDeque<ByteArray>()
    private var lastStatusHex = ""

    /** Prints [bitmap] (landscape, 8 dots per mm, the label as read) `options.copies` times. */
    suspend fun print(bitmap: LabelBitmap, options: KatasymbolPrintOptions, progress: (Double) -> Unit = {}): KatasymbolPrintReport {
        val columns = KatasymbolEncoder.columnBytes(bitmap) ?: throw KatasymbolError.LabelTooShort()
        note("print: ${bitmap.width}x${bitmap.height} px label, ${columns.columns} columns after the blank ends, ${options.copies} copies, density ${options.density}, length ${options.lengthMm} mm")
        progress(0.0)

        handshake()
        // 1. Like the editors: read the tape, BLT control, print position. None of the replies are checked.
        val tape = attempt { readTape() }
        if (tape != null) {
            note("tape: id ${tape.labelId}, ${if (tape.dieCut) "die-cut" else "continuous"}, ${tape.widthMm} x ${tape.lengthMm} mm, gap ${tape.gap}, uuid ${tape.uuidHex}")
        } else {
            note("tape: not read (no chip, or no usable reply)")
        }
        attempt { command(KatasymbolCommand.BLUETOOTH_CONTROL) }
        attempt { command(KatasymbolCommand.SET_HORIZONTAL_SHIFT, 0) }
        attempt { command(KatasymbolCommand.SET_VERTICAL_SHIFT, 0) }

        // 2. Not while printing; CHECK_DEVICE, then up to 6 s for the printer to be idle.
        var status = getStatus()
        if (status.printing) throw KatasymbolError.Busy()
        command(KatasymbolCommand.CHECK_DEVICE)
        for (i in 0 until 60) {
            timing.sleep(0.1)
            status = getStatus()
            if (status.printing) attempt { command(KatasymbolCommand.STOP_PRINT) }
            if (!status.busy) break
        }
        if (status.busy) throw KatasymbolError.NotReady()
        status.printError(sending = false)?.let { throw KatasymbolError.Device(it) }
        val dotsPerMm = katasymbolDotsPerMm(attempt { command(KatasymbolCommand.READ_DPI) })
        val continuous = options.continuousOverride ?: !(tape?.dieCut ?: false)
        note("dots per mm $dotsPerMm, tape treated as ${if (continuous) "continuous" else "die-cut"}")

        // 3. START_PRINT(0), then up to 6 s for the printer to report printing.
        command(KatasymbolCommand.START_PRINT, 0)
        val streamSizes = ArrayList<Int>()
        try {
            for (i in 0 until 60) {
                timing.sleep(0.1)
                status = getStatus()
                if (status.printing) break
            }
            if (!status.printing) throw KatasymbolError.NotStarted()

            // 4. Collated copies. Status before each label, then every buffer once there's room.
            val margins = KatasymbolEncoder.margins(options.lengthMm, columns.columns, continuous, dotsPerMm)
            note("margins left ${margins.first}, right ${margins.second} dots")
            val cache = HashMap<Boolean, KatasymbolLabelBuffers>()
            for (n in 0 until options.copies) {
                val last = n == options.copies - 1
                getStatus()
                val encoded = cache.getOrPut(last) {
                    KatasymbolEncoder.encode(columns, options.density, last, margins).also { e ->
                        e.streams.forEachIndexed { i, s ->
                            note("buffer ${i + 1}/${e.streams.size} (last: $last): ${e.buffers[i].size} bytes -> LZMA ${s.size} bytes, header ${KatasymbolPacket.hex(e.buffers[i].copyOfRange(0, 14))}")
                        }
                    }
                }
                for (stream in encoded.streams) {
                    waitForBuffer()
                    transfer(stream)
                    streamSizes.add(stream.size)
                }
                progress((n + 1).toDouble() / options.copies * 0.9)
            }

            // 5. Up to 8 s for the printer to finish, failing on any error.
            for (i in 0 until 16) {
                timing.sleep(0.5)
                status = getStatus()
                status.printError(sending = false)?.let { throw KatasymbolError.Device(it) }
                if (!status.printing) break
            }
            progress(1.0)
            note("done: pages printed ${status.pagesPrinted}")
            return KatasymbolPrintReport(tape, continuous, dotsPerMm, streamSizes.size, streamSizes, status)
        } catch (e: Exception) {
            note("print failed: ${e.message}; stopping the printer")
            // Non-cancellable, so the stop still runs when this job was cancelled.
            withContext(NonCancellable) { stop() }
            throw e
        }
    }

    /** Asks the printer to stop, then waits for it to go idle (`G15Print.stopPrint`). Best effort. */
    suspend fun stop() {
        try {
            var status = getStatus()
            if (!status.printing) return
            command(KatasymbolCommand.STOP_PRINT)
            var i = 0
            while (i < 50 && (status.printing || status.busy)) {
                timing.sleep(0.02)
                status = getStatus()
                i++
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            note("stop: ${e.message}")
        }
    }

    // Requests

    /** Polls status until the link carries replies: the first command after connecting may be lost. */
    internal suspend fun handshake(attempts: Int = 6): KatasymbolStatus {
        var lastError: Exception = KatasymbolError.Timeout(KatasymbolCommand.INQUIRY_STATUS)
        for (i in 0 until attempts) {
            try {
                val reply = command(KatasymbolCommand.INQUIRY_STATUS, timeoutMs = 1_500, retry = false)
                if (!KatasymbolStatus.isComplete(reply)) throw KatasymbolError.MalformedReply(KatasymbolCommand.INQUIRY_STATUS)
                return noteStatus(KatasymbolStatus.parse(reply))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                timing.sleep(0.3)
            }
        }
        throw lastError
    }

    internal suspend fun getStatus(): KatasymbolStatus {
        val reply = command(KatasymbolCommand.INQUIRY_STATUS, retry = true)
        if (!KatasymbolStatus.isComplete(reply)) throw KatasymbolError.MalformedReply(KatasymbolCommand.INQUIRY_STATUS)
        return noteStatus(KatasymbolStatus.parse(reply))
    }

    private fun noteStatus(status: KatasymbolStatus): KatasymbolStatus {
        // Status is polled every 20 ms while sending; log only when something changed.
        val key = status.statusBytesHex + " pages ${status.pagesPrinted}"
        if (key != lastStatusHex) {
            lastStatusHex = key
            var line = "status: ${status.statusBytesHex} printing=${status.printing} busy=${status.busy} bufferFull=${status.bufferFull} pages=${status.pagesPrinted}"
            status.batteryVolts?.let { line += " battery=$it V" }
            if (status.errors.isNotEmpty()) line += " errors=${status.errors}"
            if (status.warnings.isNotEmpty()) line += " warnings=${status.warnings}"
            note(line)
        }
        return status
    }

    /** Loaded tape (`getE11Material`); the app then has the printer read the tape again, unchecked. */
    internal suspend fun readTape(): KatasymbolTape? {
        val reply = command(KatasymbolCommand.RETURN_MATERIAL)
        attempt { command(KatasymbolCommand.START_READ_MATERIAL, 0, 0, timeoutMs = 1_000) }
        return KatasymbolTape.parse(reply)
    }

    private suspend fun waitForBuffer() {
        while (true) {
            timing.sleep(0.02)
            val status = getStatus()
            status.printError(sending = true)?.let {
                throw if (it.startsWith("Printing was stopped")) KatasymbolError.Stopped() else KatasymbolError.Device(it)
            }
            if (!status.bufferFull) return
        }
    }

    /** One stream (`G15Print.transfer`): announce it, each frame as four 128-byte writes 50 ms apart, then `BUF_FULL(0)`. */
    private suspend fun transfer(stream: ByteArray) {
        val dataFrames = KatasymbolPacket.dataFrames(stream)
        command(KatasymbolCommand.NEXT_FRAME_BULK, 512, dataFrames.size)
        for ((index, frame) in dataFrames.withIndex()) {
            currentCoroutineContext().ensureActive()
            clearInput()
            var offset = 0
            while (offset < frame.size) {
                if (offset > 0) timing.sleep(0.05)
                link.write(frame.copyOfRange(offset, minOf(offset + 128, frame.size)))
                timing.sleep(0.01)
                offset += 128
            }
            // The printer answers every data frame; any input counts as the answer.
            try {
                val chunk = link.receive(timing.acknowledgementTimeoutMs)
                note("data frame ${index + 1}/${dataFrames.size}: ack ${KatasymbolPacket.hex(chunk, 20)}")
            } catch (_: KatasymbolLinkTimeout) {
                note("data frame ${index + 1}/${dataFrames.size}: no acknowledgement")
                throw KatasymbolError.NoAcknowledgement()
            }
        }
        timing.sleep(0.02)
        command(KatasymbolCommand.BUFFER_FULL, 0)
    }

    // Frames

    internal suspend fun command(command: Int, a: Int = 0, b: Int = 0, timeoutMs: Long? = null, retry: Boolean = false): ByteArray {
        val wait = timeoutMs ?: timing.commandTimeoutMs
        for (attempt in 0 until (if (retry) 2 else 1)) {
            clearInput()
            val frame = KatasymbolPacket.command(command, a, b)
            note("-> ${KatasymbolPacket.hex(frame)}" + (if (attempt > 0) " (retry)" else ""), quiet = command == KatasymbolCommand.INQUIRY_STATUS)
            link.write(frame)
            timing.sleep(0.01)
            val reply = nextFrame(command, wait)
            if (reply != null) {
                note("<- ${KatasymbolPacket.hex(reply)}", quiet = command == KatasymbolCommand.INQUIRY_STATUS)
                return reply
            }
            note("no reply to 0x%02X within $wait ms".format(command))
        }
        throw KatasymbolError.Timeout(command)
    }

    private suspend fun nextFrame(command: Int, timeoutMs: Long): ByteArray? {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            while (frames.isNotEmpty()) {
                val f = frames.removeFirst()
                if (f.size > 7 && (f[7].toInt() and 0xFF) == command) return f
                note("dropped unrelated frame: ${KatasymbolPacket.hex(f, 16)}")
            }
            val leftMs = (deadline - System.nanoTime()) / 1_000_000
            if (leftMs <= 0) return null
            try {
                frames.addAll(parser.push(link.receive(leftMs)))
            } catch (_: KatasymbolLinkTimeout) {
                return null
            }
        }
    }

    private suspend fun clearInput() {
        frames.clear()
        parser.reset()
        link.discardPending()
    }

    /** Like Swift's `try?`: null on any failure except cancellation. */
    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Debug log line. [quiet] lines (status polls) are left out of the log. */
    private fun note(text: String, quiet: Boolean = false) {
        if (!quiet) log(text)
    }
}
