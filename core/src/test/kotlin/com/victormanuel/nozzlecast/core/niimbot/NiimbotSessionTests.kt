package com.victormanuel.nozzlecast.core.niimbot

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// End-to-end flow against a scripted printer; sequences follow niimbluelib by MultiMote (MIT License),
// src/print_tasks/D110MV4PrintTask.ts and src/packets/protocol.ts, via the iOS app's NiimbotSessionTests.

private fun frame(command: Int, vararg data: Int): ByteArray = NiimbotPacket(command, ByteArray(data.size) { data[it].toByte() }).bytes()

/** Plays a printer: every written frame is decoded and recorded, the handler's reply chunks are queued. */
private class FakePrinter(private val handler: (NiimbotPacket, Int) -> List<ByteArray>) : NiimbotLink {
    val sent = ArrayList<NiimbotPacket>()
    private val pending = ArrayDeque<ByteArray>()
    private val counts = HashMap<Int, Int>()

    override suspend fun write(bytes: ByteArray) {
        val packet = NiimbotPacket.decode(bytes)
        sent.add(packet)
        val seen = counts[packet.command] ?: 0
        counts[packet.command] = seen + 1
        pending.addAll(handler(packet, seen))
    }

    override suspend fun receive(timeoutMs: Long): ByteArray = pending.removeFirstOrNull() ?: throw NiimbotLinkTimeout()
}

private val statusDataV4 = hex("55 55 b5 10 30 30 23 28 00 c8 00 00 00 0a 00 03 01 12 ee 00 92 aa aa")
private val modelD110M = hex("5555 48 02 0910 53 aaaa")
private val heartbeatInfo96 = hex("5555 de 0a 04010417006002020100 a3 aaaa")

private fun testImage(): NiimbotEncodedImage {
    val sparse = ByteArray(12)
    sparse[4] = 0x01
    sparse[5] = 0xE0.toByte()
    val full = ByteArray(12) { 0xFF.toByte() }
    return NiimbotEncodedImage(
        96, 310,
        listOf(
            NiimbotImageRow(NiimbotImageRow.Kind.VOID, 0, 2, 0, null),
            NiimbotImageRow(NiimbotImageRow.Kind.PIXELS, 2, 1, 4, sparse),
            NiimbotImageRow(NiimbotImageRow.Kind.PIXELS, 3, 300, 96, full),
            NiimbotImageRow(NiimbotImageRow.Kind.VOID, 303, 7, 0, null),
        ),
    )
}

private fun d110mHandler(pollPages: List<Int>): (NiimbotPacket, Int) -> List<ByteArray> = { packet, seen ->
    when (packet.command) {
        0xC1 -> listOf(frame(0xC2, 3))
        0xA5 -> listOf(statusDataV4)
        0x40 -> when (packet.data[0].toInt()) {
            0x08 -> listOf(modelD110M)
            0x0A -> listOf(frame(0x4A, 3))
            else -> listOf(frame(0x00, 1))
        }
        0xDC -> if (packet.data[0].toInt() == 3) listOf(heartbeatInfo96) else emptyList()
        0x21 -> listOf(frame(0x31, 1))
        0x23 -> listOf(frame(0x33, 1))
        0x01 -> listOf(frame(0x02, 1))
        0x13 -> {
            val reply = frame(0x14, 1) // split one reply across two notifications
            listOf(reply.copyOfRange(0, 3), reply.copyOfRange(3, reply.size))
        }
        0xE3 -> listOf(frame(0xE0, 0, 1) + frame(0xD3, 0, 1) + frame(0xE4, 1)) // merged in one notification
        0xA3 -> listOf(frame(0xB3, 0, pollPages.getOrElse(seen) { pollPages.last() }, 100, 100))
        0xF3 -> listOf(frame(0xF4, 1))
        else -> emptyList()
    }
}

class NiimbotSessionTests {
    private fun fastOptions() = NiimbotPrintOptions(statusPollIntervalMs = 0)

    @Test
    fun `D110M protocol v4 flow sends the reference command sequence`() = runTest {
        val printer = FakePrinter(d110mHandler(listOf(0, 1))) // the one-way PrintStatus reply is consumed by the first poll
        val session = NiimbotSession(printer, packetIntervalMs = 0)
        val info = session.connect()
        assertEquals(2320, info.modelId)
        assertEquals(4, info.protocolVersion)
        assertEquals(96, info.printheadWidth)
        assertEquals(75, info.batteryPercent)
        assertEquals(NiimbotPrintVariant.D110M_V4, info.suggestedVariant)

        val report = session.print(listOf(NiimbotPrintPage(testImage(), copies = 1)), fastOptions())
        assertEquals(NiimbotPrintVariant.D110M_V4, report.variant)
        assertEquals(1, report.pagesPrinted)
        assertTrue(report.printEndAcknowledged)

        val afterConnect = printer.sent.map { it.command }.dropWhile { it != 0x23 }
        assertEquals(
            listOf(0x23, 0x21, 0x01, 0xA3, 0x13, 0x84, 0x83, 0x85, 0x85, 0x84, 0xE3, 0xA3, 0xF3, 0xDC),
            afterConnect,
        )
    }

    @Test
    fun `a printer error byte in print status aborts but still sends PrintEnd`() = runTest {
        val handler = d110mHandler(listOf(0))
        val printer = FakePrinter { packet, seen ->
            if (packet.command == 0xA3) listOf(frame(0xB3, 0, 0, 100, 100, 0, 0, 2, 0, 0, 0)) else handler(packet, seen)
        }
        val session = NiimbotSession(printer, packetIntervalMs = 0)
        val failure = assertFailsWith<NiimbotError.Printer> {
            session.print(listOf(NiimbotPrintPage(testImage())), fastOptions())
        }
        assertEquals(NiimbotPrinterErrorCode.LACK_PAPER, failure.code)
        assertEquals(0xF3, printer.sent.last { it.command == 0xF3 }.command)
    }

    @Test
    fun `zero copies is rejected before anything is sent`() = runTest {
        val printer = FakePrinter(d110mHandler(listOf(1)))
        val session = NiimbotSession(printer, packetIntervalMs = 0)
        assertFailsWith<NiimbotError.InvalidArgument> { session.print(listOf(NiimbotPrintPage(testImage(), copies = 0))) }
        assertTrue(printer.sent.isEmpty())
    }
}
