package com.victormanuel.nozzlecast.core.niimbot

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

// Print flows ported from niimbluelib by MultiMote (MIT License), https://github.com/MultiMote/niimbluelib
// src/print_tasks/{AbstractPrintTask,B1PrintTask,D110MV4PrintTask,D110PrintTask}.ts,
// src/packets/protocol.ts (connectNegotiate, waitUntilPrintFinishedByStatusPoll, getPrintStatus,
// printEnd) and src/client/abstract_client.ts (fetchPrinterInfo, sendPacketWaitResponse,
// waitForPacket). Kotlin port of the iOS app's NiimbotSession.swift.

/** Thrown by [NiimbotLink.receive] when nothing arrived in time. */
class NiimbotLinkTimeout : Exception("No data from the printer in time")

/** Byte transport to the printer (the Android BLE implementation lives in the app module). */
interface NiimbotLink {
    /** Writes one frame (write-without-response on the NIIMBOT characteristic). */
    suspend fun write(bytes: ByteArray)

    /**
     * Returns the next raw notification chunk, or throws [NiimbotLinkTimeout] if none arrives within
     * [timeoutMs] (any other error, such as a lost connection, is passed through). The chunk may hold a
     * partial frame or several frames.
     */
    suspend fun receive(timeoutMs: Long): ByteArray
}

class NiimbotPrintOptions(
    density: Int = 3,
    val labelType: NiimbotLabelType = NiimbotLabelType.WITH_GAPS,
    /** PrintStart 9b speed byte, D110M V4 task only (reference default 1). */
    val speed: Int = 1,
    /** Forces a print task instead of [NiimbotPrinterInfo.suggestedVariant]. */
    val variantOverride: NiimbotPrintVariant? = null,
    /** Print-head width for the pixel-count section of row packets; default is the heartbeat-reported width. */
    val printheadPixelsOverride: Int? = null,
    /** Status poll period (reference 300 ms). */
    val statusPollIntervalMs: Long = 300,
    /** Per-packet timeout while polling print status (reference 5 s). */
    val statusTimeoutMs: Long = 5_000,
    /** Per-packet timeout while sending a page (reference 10 s). */
    val pageTimeoutMs: Long = 10_000,
    /** Upper bound for one status-poll wait. The reference polls forever; null restores that. */
    val statusPollLimitMs: Long? = 120_000,
) {
    /** 1...5 (clamped). D110_M default is 3. */
    val density: Int = density.coerceIn(1, 5)
}

/** One encoded page and how many copies of it to print. */
class NiimbotPrintPage(val image: NiimbotEncodedImage, val copies: Int = 1)

/** What `connect()` learned. Optional fields are null when the printer did not answer that query. */
data class NiimbotPrinterInfo(
    val connectResult: NiimbotConnectResult,
    /** 1 for ConnectedNew, from PrinterStatusData for ConnectedV3, else 0. */
    val protocolVersion: Int,
    val supportColor: Boolean = false,
    val modelId: Int? = null,
    val printheadWidth: Int? = null,
    val hardwareVersion: String? = null,
    val softwareVersion: String? = null,
    val batteryPercent: Int? = null,
) {
    /** The variant the reference would pick for this printer. */
    val suggestedVariant: NiimbotPrintVariant
        get() = NiimbotPrintVariant.select(modelId, protocolVersion)
}

data class NiimbotPrintReport(
    val variant: NiimbotPrintVariant,
    val variantOverridden: Boolean,
    val protocolVersion: Int,
    val modelId: Int?,
    val pagesPrinted: Int,
    /** The printer answered PrintEnd with 1. False if it refused or did not answer. */
    val printEndAcknowledged: Boolean,
)

/**
 * Strictly sequential NIIMBOT session: one outstanding request at a time. Concurrent calls throw
 * [NiimbotError.Busy]. [trace] receives one line per frame ("tx 55 55 ...", "rx 55 55 ...") plus short
 * notes for on-device debugging.
 */
class NiimbotSession(
    private val link: NiimbotLink,
    private val trace: ((String) -> Unit)? = null,
    /** Delay before every write (reference Bluetooth client: 10 ms). */
    private val packetIntervalMs: Long = 10,
    /** Default per-request timeout (reference: 1 s). */
    private val requestTimeoutMs: Long = 1_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var assembler = NiimbotPacketAssembler()
    private val queue = ArrayDeque<NiimbotPacket>()
    private val busy = AtomicBoolean(false)

    /** Result of the last successful [connect]. */
    var printerInfo: NiimbotPrinterInfo? = null
        private set

    /** Variant used by the most recent [print] call. */
    var lastVariant: NiimbotPrintVariant? = null
        private set

    private var progressHandler: ((Double) -> Unit)? = null
    private var transferTotal = 0
    private var transferSent = 0
    private var pagesTotal = 0
    private var pagesDone = 0
    private var lastProgress = -1.0

    /**
     * Connect, then (for ConnectedV3) PrinterStatusData for the protocol version, then model id, battery
     * level and heartbeat printer-info (falling back to the hardware/software version queries). Only the
     * Connect exchange itself must succeed.
     */
    suspend fun connect(): NiimbotPrinterInfo {
        beginExclusive()
        try {
            return performConnect()
        } finally {
            busy.set(false)
        }
    }

    private suspend fun <T> optional(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        note("$what failed: $e")
        null
    }

    private suspend fun performConnect(): NiimbotPrinterInfo {
        assembler = NiimbotPacketAssembler()
        queue.clear()

        val connectReply = request(NiimbotPacketBuilder.connect(), requestTimeoutMs)
        val result = NiimbotParse.connectResult(connectReply)
        var info = NiimbotPrinterInfo(result, protocolVersion = 0)

        if (result == NiimbotConnectResult.CONNECTED_NEW) {
            info = info.copy(protocolVersion = 1)
        } else if (result == NiimbotConnectResult.CONNECTED_V3) {
            optional("printer status data") {
                val status = NiimbotPrinterStatusData.parse(request(NiimbotPacketBuilder.printerStatusData(), requestTimeoutMs))
                info = info.copy(protocolVersion = status.protocolVersion, supportColor = status.supportColor)
            }
        }

        optional("model id") {
            info = info.copy(modelId = NiimbotParse.modelId(request(NiimbotPacketBuilder.printerInfo(NiimbotPrinterInfoType.PRINTER_MODEL_ID), requestTimeoutMs)))
        }
        optional("battery level") {
            info = info.copy(batteryPercent = NiimbotParse.batteryLevel(request(NiimbotPacketBuilder.printerInfo(NiimbotPrinterInfoType.BATTERY_CHARGE_LEVEL), requestTimeoutMs)))
        }
        val heartbeat = optional("heartbeat printer info") {
            NiimbotHeartbeatPrinterInfo.parse(request(NiimbotPacketBuilder.heartbeat(NiimbotHeartbeatType.PRINTER_INFO), requestTimeoutMs))
        }
        if (heartbeat != null) {
            info = info.copy(
                printheadWidth = heartbeat.printheadWidth,
                hardwareVersion = heartbeat.hardwareVersion,
                softwareVersion = heartbeat.softwareVersion,
            )
        }

        printerInfo = info
        note(
            "connected: result=${info.connectResult} protocolVersion=${info.protocolVersion} " +
                "modelId=${info.modelId} printhead=${info.printheadWidth} suggestedVariant=${info.suggestedVariant}",
        )
        return info
    }

    /**
     * Prints [pages] with the reference flow of the selected variant (connecting first if needed).
     * PrintEnd (and, for D110M V4, the trailing one-way heartbeat) is attempted on failure and
     * cancellation too, like the reference's `finally`.
     */
    suspend fun print(
        pages: List<NiimbotPrintPage>,
        options: NiimbotPrintOptions = NiimbotPrintOptions(),
        progress: ((Double) -> Unit)? = null,
    ): NiimbotPrintReport {
        beginExclusive()
        try {
            if (pages.isEmpty()) throw NiimbotError.InvalidArgument("no pages to print")
            var totalPages = 0
            for (page in pages) {
                if (page.copies < 1) throw NiimbotError.InvalidArgument("copies must be >= 1 (got ${page.copies})")
                totalPages += page.copies
            }
            if (totalPages > 0xFFFF) throw NiimbotError.InvalidArgument("too many pages ($totalPages)")

            val info = printerInfo ?: performConnect()

            // Packets left over from earlier exchanges must not be mistaken for this job's replies.
            if (queue.isNotEmpty()) {
                note("discarding ${queue.size} stale packet(s)")
                queue.clear()
            }

            val variant = options.variantOverride ?: info.suggestedVariant
            lastVariant = variant
            val printheadPixels = options.printheadPixelsOverride ?: info.printheadWidth ?: 0

            // Build every page's packets before touching the printer, so encoding errors abort cleanly.
            val pagePackets = pages.map { buildPagePackets(variant, it, printheadPixels) }

            progressHandler = progress
            transferTotal = pagePackets.sumOf { it.size }
            transferSent = 0
            pagesTotal = totalPages
            pagesDone = 0
            lastProgress = -1.0
            emitProgress()
            note(
                "print: variant=$variant${if (options.variantOverride != null) " (override)" else ""} " +
                    "protocolVersion=${info.protocolVersion} modelId=${info.modelId} totalPages=$totalPages " +
                    "printheadPixels=$printheadPixels density=${options.density}",
            )

            var failure: Throwable? = null
            try {
                when (variant) {
                    NiimbotPrintVariant.B1 -> runB1(pagePackets, totalPages, options)
                    NiimbotPrintVariant.D110M_V4 -> runD110MV4(pagePackets, totalPages, options)
                    NiimbotPrintVariant.D110 -> runD110(pages, pagePackets, options)
                }
            } catch (e: Throwable) {
                failure = e
                note("print failed: $e")
            }

            // Still goes out when the print task was cancelled.
            val acknowledged = withContext(NonCancellable) { printEndSequence(variant) }

            if (failure != null) throw failure

            pagesDone = totalPages
            transferSent = transferTotal
            emitProgress()
            return NiimbotPrintReport(variant, options.variantOverride != null, info.protocolVersion, info.modelId, totalPages, acknowledged)
        } finally {
            busy.set(false)
            progressHandler = null
        }
    }

    /** Page packets in send order, excluding the V4 one-way PrintStatus that precedes them. */
    private fun buildPagePackets(variant: NiimbotPrintVariant, page: NiimbotPrintPage, printheadPixels: Int): List<NiimbotPacket> {
        val image = page.image
        val packets = ArrayList<NiimbotPacket>()
        when (variant) {
            NiimbotPrintVariant.B1 -> {
                packets.add(NiimbotPacketBuilder.pageStart())
                packets.add(NiimbotPacketBuilder.setPageSize6b(image.rows, image.cols, page.copies))
            }
            NiimbotPrintVariant.D110M_V4 -> packets.add(NiimbotPacketBuilder.setPageSize13b(image.rows, image.cols, page.copies))
            NiimbotPrintVariant.D110 -> {
                packets.add(NiimbotPacketBuilder.printClear())
                packets.add(NiimbotPacketBuilder.pageStart())
                packets.add(NiimbotPacketBuilder.setPageSize4b(image.rows, image.cols))
                packets.add(NiimbotPacketBuilder.setPrintQuantity(page.copies))
            }
        }
        packets.addAll(NiimbotPacketBuilder.imagePackets(image, printheadPixels))
        packets.add(NiimbotPacketBuilder.pageEnd())
        return packets
    }

    /** B1PrintTask. */
    private suspend fun runB1(pagePackets: List<List<NiimbotPacket>>, totalPages: Int, options: NiimbotPrintOptions) {
        request(NiimbotPacketBuilder.setDensity(options.density), requestTimeoutMs)
        request(NiimbotPacketBuilder.setLabelType(options.labelType), requestTimeoutMs)
        request(NiimbotPacketBuilder.printStart7b(totalPages), requestTimeoutMs)
        for (packets in pagePackets) sendAll(packets, options.pageTimeoutMs)
        waitUntilPrinted(totalPages, options)
    }

    /** D110MV4PrintTask. */
    private suspend fun runD110MV4(pagePackets: List<List<NiimbotPacket>>, totalPages: Int, options: NiimbotPrintOptions) {
        request(NiimbotPacketBuilder.setLabelType(options.labelType), requestTimeoutMs)
        request(NiimbotPacketBuilder.setDensity(options.density), requestTimeoutMs)
        request(NiimbotPacketBuilder.printStart9b(totalPages, NiimbotPageColor.SINGLE_COLOR, options.speed), requestTimeoutMs)
        for (packets in pagePackets) {
            // Reference: "B21_PRO does not respond on first packet after PrintStart if using Bluetooth
            // connection. Originally PrintStatus is sent, no response waited."
            transmit(NiimbotPacketBuilder.printStatus())
            sendAll(packets, options.pageTimeoutMs)
        }
        waitUntilPrinted(totalPages, options)
    }

    /** D110PrintTask: waitForPageFinished after every page, then waitForFinished (which polls again). */
    private suspend fun runD110(pages: List<NiimbotPrintPage>, pagePackets: List<List<NiimbotPacket>>, options: NiimbotPrintOptions) {
        request(NiimbotPacketBuilder.setDensity(options.density), requestTimeoutMs)
        request(NiimbotPacketBuilder.setLabelType(options.labelType), requestTimeoutMs)
        request(NiimbotPacketBuilder.printStart1b(), requestTimeoutMs)
        var pagesPrinted = 0
        for (index in pagePackets.indices) {
            sendAll(pagePackets[index], options.pageTimeoutMs)
            pagesPrinted += pages[index].copies
            waitUntilPrinted(pagesPrinted, options)
        }
        waitUntilPrinted(pagesPrinted, options)
    }

    /** PrintEnd (+ V4 trailing one-way Heartbeat). Never throws. */
    private suspend fun printEndSequence(variant: NiimbotPrintVariant): Boolean {
        val acknowledged = try {
            val reply = request(NiimbotPacketBuilder.printEnd(), requestTimeoutMs)
            try {
                NiimbotParse.boolean(reply)
            } catch (_: NiimbotError) {
                false
            }
        } catch (e: Exception) {
            note("printEnd failed: $e")
            return false
        }
        if (variant == NiimbotPrintVariant.D110M_V4) {
            // Reference: "B21_PRO drops the first packet after PrintEnd. Originally Heartbeat is sent, no response waited."
            try {
                transmit(NiimbotPacketBuilder.heartbeat(NiimbotHeartbeatType.ADVANCED_1))
            } catch (e: Exception) {
                note("trailing heartbeat failed: $e")
            }
        }
        return acknowledged
    }

    /** waitUntilPrintFinishedByStatusPoll: every poll interval, PrintStatus (2 attempts) until `page` reaches [pages]. */
    private suspend fun waitUntilPrinted(pages: Int, options: NiimbotPrintOptions) {
        val started = clock()
        while (true) {
            sleepMs(options.statusPollIntervalMs)
            val status = printStatus(attempts = 2, timeoutMs = options.statusTimeoutMs)
            pagesDone = maxOf(pagesDone, minOf(status.page, pagesTotal))
            emitProgress()
            if (status.page >= pages) return
            val limit = options.statusPollLimitMs
            if (limit != null && clock() - started >= limit) throw NiimbotError.PrintTimeout(status.page, pages)
        }
    }

    /** getPrintStatus(tries): retries any failure, then throws for a nonzero error byte. */
    private suspend fun printStatus(attempts: Int, timeoutMs: Long): NiimbotPrintStatus {
        var lastError: Exception = NiimbotError.Timeout(NiimbotCommand.PRINT_STATUS)
        var reply: NiimbotPacket? = null
        for (attempt in 0 until maxOf(1, attempts)) {
            try {
                reply = request(NiimbotPacketBuilder.printStatus(), timeoutMs)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                note("print status attempt ${attempt + 1} failed: $e")
            }
        }
        val packet = reply ?: throw lastError
        val status = NiimbotPrintStatus.parse(packet)
        if (status.error != 0) throw NiimbotError.Printer(NiimbotPrinterErrorCode(status.error))
        return status
    }

    private suspend fun sendAll(packets: List<NiimbotPacket>, timeoutMs: Long) {
        for (packet in packets) {
            if (NiimbotCommandMap.expectedResponses(packet.command) == null) transmit(packet) else request(packet, timeoutMs)
            transferSent += 1
            emitProgress()
        }
    }

    /** Sends [packet] and waits for one of its expected responses. */
    private suspend fun request(packet: NiimbotPacket, timeoutMs: Long): NiimbotPacket {
        val expected = NiimbotCommandMap.expectedResponses(packet.command)
            ?: throw NiimbotError.InvalidArgument("command 0x${NiimbotHex.byte(packet.command)} has no response")
        transmit(packet)
        return waitForResponse(packet.command, expected, timeoutMs)
    }

    private suspend fun transmit(packet: NiimbotPacket) {
        packet.validate()
        currentCoroutineContext().ensureActive()
        sleepMs(packetIntervalMs)
        val bytes = packet.bytes()
        trace?.invoke("tx " + NiimbotHex.string(bytes))
        link.write(bytes)
    }

    /**
     * Reads until a packet with an id in [expected] arrives. In_PrintError throws [NiimbotError.Printer],
     * In_NotSupported throws [NiimbotError.NotSupported]; anything else (page index 0xE0, check line
     * 0xD3, late replies) is skipped.
     */
    private suspend fun waitForResponse(command: Int, expected: List<Int>, timeoutMs: Long): NiimbotPacket {
        val deadline = clock() + timeoutMs
        while (true) {
            while (queue.isNotEmpty()) {
                val packet = queue.removeFirst()
                if (packet.command in expected) return packet
                if (packet.command == NiimbotResponse.PRINT_ERROR) throw NiimbotError.Printer(NiimbotParse.printError(packet))
                if (packet.command == NiimbotResponse.NOT_SUPPORTED) throw NiimbotError.NotSupported(command)
                note("skipped 0x${NiimbotHex.byte(packet.command)} while waiting for reply to 0x${NiimbotHex.byte(command)}")
            }

            val remaining = deadline - clock()
            if (remaining <= 0) {
                discardPartialFrame()
                throw NiimbotError.Timeout(command)
            }

            val chunk = try {
                link.receive(remaining)
            } catch (_: NiimbotLinkTimeout) {
                discardPartialFrame()
                throw NiimbotError.Timeout(command)
            } catch (e: Throwable) {
                discardPartialFrame()
                throw e
            }

            val droppedBefore = assembler.droppedByteCount
            val packets = assembler.feed(chunk)
            val dropped = assembler.droppedByteCount - droppedBefore
            if (dropped > 0) note("dropped $dropped garbage byte(s)")
            for (packet in packets) {
                trace?.invoke("rx " + NiimbotHex.string(packet.bytes()))
                queue.addLast(packet)
            }
        }
    }

    private fun discardPartialFrame() {
        if (assembler.pendingByteCount > 0) {
            note("discarding ${assembler.pendingByteCount} byte(s) of incomplete frame")
            assembler.reset()
        }
    }

    private fun beginExclusive() {
        if (!busy.compareAndSet(false, true)) throw NiimbotError.Busy()
    }

    private fun note(message: String) {
        trace?.invoke("note $message")
    }

    private suspend fun sleepMs(ms: Long) {
        if (ms > 0) delay(ms)
    }

    private fun emitProgress() {
        val handler = progressHandler ?: return
        val transfer = if (transferTotal > 0) transferSent.toDouble() / transferTotal else 1.0
        val printed = if (pagesTotal > 0) pagesDone.toDouble() / pagesTotal else 1.0
        val value = minOf(1.0, 0.5 * transfer + 0.5 * printed)
        if (value >= 1.0 && lastProgress >= 1.0) return
        if (value - lastProgress >= 0.01 || (value >= 1.0 && lastProgress < 1.0)) {
            lastProgress = value
            handler(value)
        }
    }
}
