package com.victormanuel.nozzlecast.core.niimbot

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// Golden vectors come from niimbluelib by MultiMote (MIT License), src/test/dumps.ts and the comments in
// src/packets/packet_generator.ts, via the iOS app's NiimbotPacketTests.

fun hex(text: String): ByteArray = NiimbotHex.bytes(text) ?: error("bad hex literal: $text")

class NiimbotPacketTests {
    @Test
    fun `connect has the leading three byte`() {
        assertContentEquals(hex("03 5555 c1 01 01 c1 aaaa"), NiimbotPacketBuilder.connect().bytes())
    }

    @Test
    fun `simple requests match the dumps`() {
        assertContentEquals(hex("55 55 a5 01 01 a5 aa aa"), NiimbotPacketBuilder.printerStatusData().bytes())
        assertContentEquals(hex("55 55 40 01 08 49 aa aa"), NiimbotPacketBuilder.printerInfo(NiimbotPrinterInfoType.PRINTER_MODEL_ID).bytes())
        assertContentEquals(hex("55 55 40 01 0a 4b aa aa"), NiimbotPacketBuilder.printerInfo(NiimbotPrinterInfoType.BATTERY_CHARGE_LEVEL).bytes())
        assertContentEquals(hex("55 55 dc 01 03 de aa aa"), NiimbotPacketBuilder.heartbeat(NiimbotHeartbeatType.PRINTER_INFO).bytes())
        assertContentEquals(hex("55 55 dc 01 01 dc aa aa"), NiimbotPacketBuilder.heartbeat(NiimbotHeartbeatType.ADVANCED_1).bytes())
    }

    @Test
    fun `print setup builders`() {
        assertContentEquals(hex("55 55 21 01 03 23 aa aa"), NiimbotPacketBuilder.setDensity(3).bytes())
        assertContentEquals(hex("55 55 23 01 01 23 aa aa"), NiimbotPacketBuilder.setLabelType(NiimbotLabelType.WITH_GAPS).bytes())
        assertContentEquals(hex("55 55 01 01 01 01 aa aa"), NiimbotPacketBuilder.printStart1b().bytes())
        assertContentEquals(hex("55 55 01 07 00 03 00 00 00 00 00 05 aa aa"), NiimbotPacketBuilder.printStart7b(3).bytes())
        assertContentEquals(hex("55 55 01 09 00 02 00 00 00 00 00 01 00 0b aa aa"), NiimbotPacketBuilder.printStart9b(2, speed = 1).bytes())
        assertContentEquals(hex("55 55 13 04 01 36 00 60 40 aa aa"), NiimbotPacketBuilder.setPageSize4b(310, 96).bytes())
        assertContentEquals(hex("55 55 13 06 01 36 00 60 00 02 40 aa aa"), NiimbotPacketBuilder.setPageSize6b(310, 96, 2).bytes())
        assertContentEquals(
            hex("55 55 13 0d 01 36 00 60 00 02 00 00 00 00 00 00 00 4b aa aa"),
            NiimbotPacketBuilder.setPageSize13b(310, 96, 2).bytes(),
        )
        assertContentEquals(hex("55 55 15 02 00 02 15 aa aa"), NiimbotPacketBuilder.setPrintQuantity(2).bytes())
        assertContentEquals(hex("55 55 f3 01 01 f3 aa aa"), NiimbotPacketBuilder.printEnd().bytes())
        assertContentEquals(hex("55 55 e3 01 01 e3 aa aa"), NiimbotPacketBuilder.pageEnd().bytes())
    }

    @Test
    fun `decode round trip and errors`() {
        assertEquals(NiimbotPacket(0xC2, byteArrayOf(3)), NiimbotPacket.decode(hex("55 55 c2 01 03 c0 aa aa")))
        assertEquals(NiimbotPacketBuilder.connect(), NiimbotPacket.decode(NiimbotPacketBuilder.connect().bytes()))
        for (bad in listOf("55 55 c2 01 03 c1 aa aa", "55 55 c2 01 03 c0 aa ab", "55 54 c2 01 03 c0 aa aa", "55 55 c2 02 03 c0 aa aa", "55 55 c2 01")) {
            assertFailsWith<NiimbotError.MalformedPacket> { NiimbotPacket.decode(hex(bad)) }
        }
    }

    @Test
    fun `oversized payload is rejected`() {
        assertFailsWith<NiimbotError.PacketTooLarge> { NiimbotPacket(0x85, ByteArray(256)).validate() }
        assertFailsWith<NiimbotError.PacketTooLarge> {
            NiimbotPacketBuilder.printBitmapRow(0, 1, ByteArray(250) { 0xFF.toByte() }, printheadPixels = 0)
        }
        NiimbotPacket(0x85, ByteArray(255)).validate()
    }

    @Test
    fun `indexed row golden vector`() {
        // 5555 83 0e 007e 000400 01 0027 0028 0029 002a fa aaaa (packet_generator.ts comment)
        val row = ByteArray(12)
        row[4] = 0x01
        row[5] = 0xE0.toByte()
        val expected = hex("5555 83 0e 007e 000400 01 0027 0028 0029 002a fa aaaa")
        assertContentEquals(expected, NiimbotPacketBuilder.printBitmapRowIndexed(0x7E, 1, row, 0).bytes())
        assertContentEquals(expected, NiimbotPacketBuilder.printBitmapRowIndexed(0x7E, 1, row, 96).bytes())
        assertFailsWith<NiimbotError.InvalidArgument> {
            NiimbotPacketBuilder.printBitmapRowIndexed(0, 1, byteArrayOf(0x7F, 0), 0)
        }
    }

    @Test
    fun `bitmap row split and total`() {
        val full = ByteArray(12) { 0xFF.toByte() }
        assertContentEquals(
            hex("55 55 85 12 00 03 20 20 20 ff ff ff ff ff ff ff ff ff ff ff ff ff 4b aa aa"),
            NiimbotPacketBuilder.printBitmapRow(3, 255, full, 96).bytes(),
        )
        assertContentEquals(
            hex("55 55 85 12 00 03 00 60 00 01 ff ff ff ff ff ff ff ff ff ff ff ff f5 aa aa"),
            NiimbotPacketBuilder.printBitmapRow(3, 1, full, 0).bytes(),
        )
    }

    @Test
    fun `empty row and repeat limits`() {
        assertContentEquals(hex("55 55 84 03 00 00 02 85 aa aa"), NiimbotPacketBuilder.printEmptyRow(0, 2).bytes())
        assertFailsWith<NiimbotError.InvalidArgument> { NiimbotPacketBuilder.printEmptyRow(0, 0) }
        assertFailsWith<NiimbotError.InvalidArgument> { NiimbotPacketBuilder.printEmptyRow(0, 256) }
        assertFailsWith<NiimbotError.InvalidArgument> { NiimbotPacketBuilder.printEmptyRow(70_000, 1) }
    }

    @Test
    fun `runs longer than 255 are split`() {
        val full = ByteArray(12) { 0xFF.toByte() }
        val run = NiimbotImageRow(NiimbotImageRow.Kind.PIXELS, 3, 300, 96, full)
        assertEquals(
            listOf(
                hex("55 55 85 12 00 03 20 20 20 ff ff ff ff ff ff ff ff ff ff ff ff ff 4b aa aa").toList(),
                hex("55 55 85 12 01 02 20 20 20 2d ff ff ff ff ff ff ff ff ff ff ff ff 99 aa aa").toList(),
            ),
            NiimbotPacketBuilder.rowPackets(run, 96).map { it.bytes().toList() },
        )
        val void = NiimbotImageRow(NiimbotImageRow.Kind.VOID, 0, 600, 0, null)
        assertEquals(
            listOf(listOf<Byte>(0, 0, -1), listOf<Byte>(0, -1, -1), listOf<Byte>(1, -2, 90)),
            NiimbotPacketBuilder.rowPackets(void, 96).map { it.data.toList() },
        )
    }

    @Test
    fun `total mode quirk writes low then high`() {
        val count = NiimbotPacketBuilder.countPixelsForBitmapPacket(ByteArray(40) { 0xFF.toByte() }, 96)
        assertEquals(320, count.total)
        assertContentEquals(byteArrayOf(0x00, 0x40, 0x01), count.parts)
    }

    @Test
    fun `assembler reassembles split and merged frames and resyncs`() {
        val a = NiimbotPacket(0xB3, byteArrayOf(0, 1, 100, 100)).bytes()
        val b = NiimbotPacket(0xE4, byteArrayOf(1)).bytes()
        val assembler = NiimbotPacketAssembler()
        assertEquals(emptyList(), assembler.feed(a.copyOfRange(0, 3)))
        val out = assembler.feed(a.copyOfRange(3, a.size) + byteArrayOf(0x12, 0x34) + b)
        assertEquals(listOf(0xB3, 0xE4), out.map { it.command })
        assertEquals(2, assembler.droppedByteCount)
    }
}
