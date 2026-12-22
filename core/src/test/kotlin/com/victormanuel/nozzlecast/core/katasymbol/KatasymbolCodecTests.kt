package com.victormanuel.nozzlecast.core.katasymbol

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Golden vectors come from the reference driver khromov/supvan-katasymbol-printer-web-ui (MIT) via the iOS
// app's KatasymbolLabel tests.
class KatasymbolCodecTests {
    private class LzmaVector(val name: String, val inLen: Int, val inHash: String, val len: Int, val hash: String, val hex: String?)

    private val lzmaVectors = listOf(
        LzmaVector("one", 1, "af63fc4c860222ec", 19, "cc0b5bb13d0b2ed2", "5d00200000010000000000000000207ffc0000"),
        LzmaVector("three", 3, "bf6bca185d6e4119", 21, "2758c388894f9d45", "5d00200000030000000000000000038252bd212180"),
        LzmaVector("zeros4000", 4000, "94eb5aa73e186ba5", 40, "36c7b802e34aec82", "5d00200000a00f00000000000000006ffdffffa3b7ff473e481572396151b89228e6a37174c82900"),
        LzmaVector("pattern4000", 4000, "fb70ae8c28c61768", 1150, "56e3712dcf7650d3", null),
        LzmaVector("sparse4000", 4000, "845353e811dec302", 1300, "6f603ba9615c13f3", null),
        LzmaVector("noise777", 777, "1883ce8202ae3f73", 294, "51b7631466ab987d", null),
        LzmaVector("abc300", 300, "1a498171afa396c5", 25, "fa436b59cbc2b07b", "5d002000002c0100000000000000309888ad4b36ed1bb20000"),
        LzmaVector("far4000", 4000, "ec6a6879dc0a914d", 315, "771e9a8e6f0dc8c9", null),
        LzmaVector("mixed4000", 4000, "9436dcbbadf31829", 1460, "a888260102d12fbe", null),
    )

    @Test
    fun lzmaStreamsMatchTheReferenceEncoder() {
        for (v in lzmaVectors) {
            val input = lzmaInput(v.name)
            assertEquals(v.inLen, input.size, v.name)
            assertEquals(v.inHash, fnv(input), "${v.name} input")
            val stream = KatasymbolLZMA.compress(input)
            assertEquals(v.len, stream.size, "${v.name} length")
            assertEquals(v.hash, fnv(stream), "${v.name} hash")
            v.hex?.let { assertEquals(it, hexString(stream), v.name) }
        }
    }

    @Test
    fun lzmaHeaderIsLzmaAloneWithEightKilobyteDictionary() {
        val stream = KatasymbolLZMA.compress(ByteArray(4000))
        val expected = intArrayOf(0x5D, 0x00, 0x20, 0x00, 0x00, 0xA0, 0x0F, 0, 0, 0, 0, 0, 0, 0x00)
        assertContentEquals(ByteArray(14) { expected[it].toByte() }, stream.copyOf(14))
        assertTrue(stream.size < 64)
    }

    @Test
    fun commandFramesMatchTheReferenceDriver() {
        assertEquals("7e5a0c001001aa110100000100000000", hexString(KatasymbolPacket.command(0x11)))
        assertEquals("7e5a0c001001aa5c0600000100020300", hexString(KatasymbolPacket.command(0x5C, 512, 3)))
        assertEquals("7e5a0c001001aa38fe010001feff0000", hexString(KatasymbolPacket.command(0x38, 0xFFFE)))
        assertEquals("7e5a0c001001aa100100000100000000", hexString(KatasymbolPacket.command(0x10, 0)))
    }

    @Test
    fun dataFramesMatchTheReferenceDriver() {
        val stream = ByteArray(1234) { (it * 13 + 5).toByte() }
        val frames = KatasymbolPacket.dataFrames(stream)
        assertEquals(listOf("d8ad8f37f8393425", "8942dd04e02036eb", "c1e39eb1729f67fb"), frames.map { fnv(it) })
        assertTrue(frames.all { it.size == 512 })
    }

    @Test
    fun parserReassemblesSplitFramesAndResynchronises() {
        val a = KatasymbolPacket.command(0x11)
        val b = KatasymbolPacket.command(0x12, 7, 9)
        val parser = KatasymbolFrameParser()
        val stream = byteArrayOf(0x00, 0x7E, 0x01) + a + b
        val frames = ArrayList<ByteArray>()
        for (byte in stream) frames += parser.push(byteArrayOf(byte))
        assertEquals(2, frames.size)
        assertContentEquals(a, frames[0])
        assertContentEquals(b, frames[1])
        assertEquals(2, parser.push(a + b).size)
        assertTrue(KatasymbolFrameParser().push(a.copyOf(10)).isEmpty())
    }

    private class EncVector(val name: String, val w: Int, val h: Int, val continuous: Boolean, val last: Boolean, val density: Int, val lengthMm: Int, val columns: Int, val left: Int, val right: Int, val buffers: List<Pair<String, String>>)

    private val encoderVectors = listOf(
        EncVector("cont-176x96", 176, 96, true, true, 4, 22, 144, 16, 16, listOf("ec72ece46e74fbeb" to "37030e5390000c00100010000000")),
        EncVector("die-480x88", 480, 88, false, true, 7, 60, 448, 16, 16, listOf("c9c2a971a6d6debd" to "4906025f4c010c00100010000000", "e40e78798d9da3cd" to "4e030c5f74000c00100010000000")),
        EncVector("long-1000x96", 1000, 96, false, false, 1, 125, 968, 16, 16, listOf("848ec847697133d0" to "840602474c010c00100010000000", "cc0465adc727dfba" to "9d0600474c010c00100010000000", "95ee1d12a69d06ce" to "6e05044730010c00100010000000")),
        EncVector("thin-100x40", 100, 40, true, true, 3, 12, 68, 16, 16, listOf("90a656248ca72ebb" to "11010e4f44000c00100010000000")),
    )

    @Test
    fun buffersMatchTheReferenceDriver() {
        for (v in encoderVectors) {
            val raster = assertNotNull(KatasymbolEncoder.columnBytes(syntheticBitmap(v.w, v.h)), v.name)
            assertEquals(v.columns, raster.columns, v.name)
            val margins = KatasymbolEncoder.margins(v.lengthMm, raster.columns, v.continuous)
            assertEquals(v.left, margins.first, "${v.name} left")
            assertEquals(v.right, margins.second, "${v.name} right")
            val encoded = KatasymbolEncoder.encode(raster, v.density, v.last, margins, compress = { it })
            assertEquals(v.buffers.size, encoded.buffers.size, v.name)
            v.buffers.forEachIndexed { i, (h, header) ->
                assertEquals(h, fnv(encoded.buffers[i]), "${v.name} buffer $i")
                assertEquals(header, hexString(encoded.buffers[i].copyOf(14)), "${v.name} header $i")
            }
        }
    }

    @Test
    fun marginsMatchTheReferenceDriver() {
        // (length mm, columns, continuous, dots per mm, left, right) from the reference e11Margins.
        val cases = listOf(
            listOf(22, 144, 0, 8.0, 16, 16), listOf(30, 224, 0, 7.9, 6, 7), listOf(30, 224, 1, 7.9, 15, 15),
            listOf(12, 100, 0, 7.5, 4, 4), listOf(25, 160, 0, 8.0, 20, 20),
        )
        for (c in cases) {
            val m = KatasymbolEncoder.margins(c[0] as Int, c[1] as Int, c[2] == 1, c[3] as Double)
            assertEquals(c[4], m.first, "$c left")
            assertEquals(c[5], m.second, "$c right")
        }
    }

    @Test
    fun tooShortLabelHasNoColumns() {
        assertEquals(null, KatasymbolEncoder.columnBytes(syntheticBitmap(32, 40)))
    }
}
