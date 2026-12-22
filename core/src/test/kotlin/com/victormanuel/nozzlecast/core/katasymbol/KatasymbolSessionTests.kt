package com.victormanuel.nozzlecast.core.katasymbol

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private class FakePrinter(
    private val coverOpen: Boolean = false,
    private val startsPrinting: Boolean = true,
) : KatasymbolLink {
    val commands = ArrayList<Int>()
    var dataBytes = 0
    private var printing = false
    private val replies = ArrayDeque<ByteArray>()
    private var partial = ByteArray(0)
    private var inData = false

    private fun frame(cmd: Int, size: Int = 30, fill: (ByteArray) -> Unit = {}): ByteArray {
        val f = ByteArray(size)
        f[0] = 0x7E; f[1] = 0x5A
        f[2] = ((size - 4) and 0xFF).toByte(); f[3] = ((size - 4) shr 8).toByte()
        f[7] = cmd.toByte()
        fill(f)
        return f
    }

    override suspend fun write(bytes: ByteArray) {
        if (inData || (bytes.size >= 4 && bytes[2] == 0xFC.toByte() && bytes[3] == 0x01.toByte())) {
            inData = true
            partial += bytes
            if (partial.size >= 512) {
                dataBytes += partial.size
                partial = ByteArray(0)
                inData = false
                replies.add(byteArrayOf(0x7E, 0x5A, 0x00, 0x00))
            }
            return
        }
        val cmd = bytes[7].toInt() and 0xFF
        commands.add(cmd)
        when (cmd) {
            KatasymbolCommand.START_PRINT -> printing = startsPrinting
            KatasymbolCommand.STOP_PRINT -> printing = false
        }
        replies.add(
            if (cmd == KatasymbolCommand.INQUIRY_STATUS) {
                frame(cmd) { f ->
                    if (printing) { f[15] = 0x04; f[16] = 0x40 }
                    if (coverOpen) f[16] = (f[16].toInt() or 0x08).toByte()
                }
            } else {
                frame(cmd, if (cmd == KatasymbolCommand.RETURN_MATERIAL) 50 else 30)
            },
        )
    }

    override suspend fun receive(timeoutMs: Long): ByteArray = replies.removeFirstOrNull() ?: throw KatasymbolLinkTimeout()
    override suspend fun discardPending() { replies.clear() }
}

class KatasymbolSessionTests {
    private fun print(printer: FakePrinter, copies: Int = 1, width: Int = 176): KatasymbolPrintReport = runBlocking {
        KatasymbolSession(printer, KatasymbolTiming.NONE).print(
            syntheticBitmap(width, 96),
            KatasymbolPrintOptions(lengthMm = 22, copies = copies),
        )
    }

    @Test
    fun printsAllBuffersAndFinishes() {
        val printer = FakePrinter()
        val report = print(printer, copies = 2)
        assertEquals(2, report.bufferCount)
        assertEquals(2, printer.commands.count { it == KatasymbolCommand.BUFFER_FULL })
        assertEquals(2, printer.commands.count { it == KatasymbolCommand.NEXT_FRAME_BULK })
        assertTrue(printer.commands.indexOf(KatasymbolCommand.START_PRINT) < printer.commands.indexOf(KatasymbolCommand.NEXT_FRAME_BULK))
        assertTrue(printer.dataBytes > 0 && printer.dataBytes % 512 == 0)
    }

    @Test
    fun coverOpenStopsBeforePrinting() {
        val printer = FakePrinter(coverOpen = true)
        val e = assertFailsWith<KatasymbolError.Device> { print(printer) }
        assertEquals("Cover is open", e.message)
        assertTrue(KatasymbolCommand.START_PRINT !in printer.commands)
    }

    @Test
    fun printerThatNeverStartsIsReportedAndStopped() {
        val printer = FakePrinter(startsPrinting = false)
        assertFailsWith<KatasymbolError.NotStarted> { print(printer) }
        assertTrue(KatasymbolCommand.START_PRINT in printer.commands)
    }

    @Test
    fun aLabelThatIsTooShortIsRejectedBeforeAnyIo() {
        val printer = FakePrinter()
        assertFailsWith<KatasymbolError.LabelTooShort> { print(printer, width = 32) }
        assertTrue(printer.commands.isEmpty())
    }
}
