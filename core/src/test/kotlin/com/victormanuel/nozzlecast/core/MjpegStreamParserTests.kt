package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.network.MjpegStreamClient
import com.victormanuel.nozzlecast.core.network.MjpegStreamParser
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MjpegStreamParserTests {
    @Test
    fun `extractBoundary parses unquoted quoted leading dashes uppercase and extra params`() {
        assertEquals("frame", MjpegStreamParser.extractBoundary("multipart/x-mixed-replace; boundary=frame"))
        assertEquals(
            "frame-123",
            MjpegStreamParser.extractBoundary("""multipart/x-mixed-replace; charset=utf-8; BOUNDARY="frame-123"; q=1"""),
        )
        assertEquals(
            "--frame",
            MjpegStreamParser.extractBoundary("multipart/x-mixed-replace; boundary=--frame"),
        )
        assertNull(MjpegStreamParser.extractBoundary("image/jpeg"))
        assertNull(MjpegStreamParser.extractBoundary("multipart/x-mixed-replace"))
        assertNull(MjpegStreamParser.extractBoundary("multipart/x-mixed-replace; boundary=\"\""))
        assertNull(MjpegStreamParser.extractBoundary(null))
    }

    @Test
    fun `multipart with Content-Length preserves exact frames including embedded EXIF thumbnail`() = runTest {
        val frame1 = makeSyntheticJpegWithExif(byteArrayOf(0x11, 0x22, 0x33))
        val frame2 = makeSyntheticJpeg(byteArrayOf(0x44, 0x55, 0x66, 0x77))

        val payload = ByteArrayOutputStream().apply {
            write("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame1.size}\r\n\r\n".encodeToByteArray())
            write(frame1)
            write("\r\n--frame\r\nContent-Type: image/jpeg\r\ncontent-length: ${frame2.size}\r\n\r\n".encodeToByteArray())
            write(frame2)
            write("\r\n--frame--\r\n".encodeToByteArray())
        }.toByteArray()

        val received = mutableListOf<ByteArray>()
        MjpegStreamParser.readFrames(
            input = ByteArrayInputStream(payload),
            contentType = "multipart/x-mixed-replace; boundary=frame",
        ) { received += it }

        assertEquals(2, received.size)
        assertContentEquals(frame1, received[0])
        assertContentEquals(frame2, received[1])
    }

    @Test
    fun `multipart without Content-Length parses cleanly when streamed in 1-byte and 7-byte chunks`() = runTest {
        val frame1 = makeSyntheticJpeg(byteArrayOf(0x01, 0x02, 0x03))
        val frame2 = makeSyntheticJpeg(byteArrayOf(0x04, 0x05, 0x06, 0x07, 0x08))
        val frame3 = makeSyntheticJpeg(byteArrayOf(0x09, 0x0A))

        val payload = ByteArrayOutputStream().apply {
            write("--frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(frame1)
            write("\r\n--frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(frame2)
            write("\r\n--frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(frame3)
            write("\r\n--frame--\r\n".encodeToByteArray())
        }.toByteArray()

        for (chunkSize in listOf(1, 7)) {
            val received = mutableListOf<ByteArray>()
            MjpegStreamParser.readFrames(
                input = ChunkedInputStream(payload, chunkSize),
                contentType = "multipart/x-mixed-replace; boundary=frame",
            ) { received += it }

            assertEquals(3, received.size, "Failed for chunkSize=$chunkSize")
            assertContentEquals(frame1, received[0])
            assertContentEquals(frame2, received[1])
            assertContentEquals(frame3, received[2])
        }
    }

    @Test
    fun `multipart handles boundary header prefixed with double dashes`() = runTest {
        val frame1 = makeSyntheticJpeg(byteArrayOf(0x10, 0x20))
        val frame2 = makeSyntheticJpeg(byteArrayOf(0x30, 0x40))

        val payload = ByteArrayOutputStream().apply {
            write("----frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(frame1)
            write("\r\n----frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(frame2)
            write("\r\n----frame--\r\n".encodeToByteArray())
        }.toByteArray()

        val received = mutableListOf<ByteArray>()
        MjpegStreamParser.readFrames(
            input = ByteArrayInputStream(payload),
            contentType = "multipart/x-mixed-replace; boundary=--frame",
        ) { received += it }

        assertEquals(2, received.size)
        assertContentEquals(frame1, received[0])
        assertContentEquals(frame2, received[1])
    }

    @Test
    fun `multipart skips empty and non-JPEG parts without throwing`() = runTest {
        val validFrame = makeSyntheticJpeg(byteArrayOf(0x5A, 0x5B))

        val payload = ByteArrayOutputStream().apply {
            write("--frame\r\nContent-Type: text/plain\r\n\r\nnot-a-jpeg".encodeToByteArray())
            write("\r\n--frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write("\r\n--frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(validFrame)
            write("\r\n--frame--\r\n".encodeToByteArray())
        }.toByteArray()

        val received = mutableListOf<ByteArray>()
        MjpegStreamParser.readFrames(
            input = ByteArrayInputStream(payload),
            contentType = "multipart/x-mixed-replace; boundary=frame",
        ) { received += it }

        assertEquals(1, received.size)
        assertContentEquals(validFrame, received[0])
    }

    @Test
    fun `single image jpeg content type emits one frame`() = runTest {
        val frame = makeSyntheticJpeg(byteArrayOf(0x71, 0x72, 0x73))
        val received = mutableListOf<ByteArray>()

        MjpegStreamParser.readFrames(
            input = ByteArrayInputStream(frame),
            contentType = "image/jpeg",
        ) { received += it }

        assertEquals(1, received.size)
        assertContentEquals(frame, received[0])
    }

    @Test
    fun `fallback JPEG marker scanner parses concatenated JPEGs including APP1 EXIF thumbnail`() = runTest {
        val frame1 = makeSyntheticJpegWithExif(byteArrayOf(0x21, 0x22, 0x23))
        val frame2 = makeSyntheticJpeg(byteArrayOf(0x31, 0x32, 0x33, 0x34))

        val payload = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x00, 0x0D, 0x0A))
            write(frame1)
            write(frame2)
        }.toByteArray()

        val received = mutableListOf<ByteArray>()
        MjpegStreamParser.readFrames(
            input = ChunkedInputStream(payload, 5),
            contentType = null,
        ) { received += it }

        assertEquals(2, received.size)
        assertContentEquals(frame1, received[0])
        assertContentEquals(frame2, received[1])
    }

    @Test
    fun `frame exceeding maxFrameBytes throws IOException`() = runTest {
        val bigFrame = makeSyntheticJpeg(ByteArray(256) { 0x42 })
        val payload = ByteArrayOutputStream().apply {
            write("--frame\r\nContent-Type: image/jpeg\r\n\r\n".encodeToByteArray())
            write(bigFrame)
            write("\r\n--frame--\r\n".encodeToByteArray())
        }.toByteArray()

        assertThrows<IOException> {
            MjpegStreamParser.readFrames(
                input = ByteArrayInputStream(payload),
                contentType = "multipart/x-mixed-replace; boundary=frame",
                maxFrameBytes = 64,
            ) {}
        }
    }

    @Test
    fun `redactUrlForLogging redacts token query param while preserving host path and fps`() {
        val redacted = MjpegStreamClient.redactUrlForLogging(
            "https://bambuddy.example.com/api/v1/printers/2/camera/stream?fps=15&token=super-secret-tok-123",
        )
        assertEquals(
            "https://bambuddy.example.com/api/v1/printers/2/camera/stream?fps=15&token=REDACTED",
            redacted,
        )
    }

    private fun makeSyntheticJpeg(scanBytes: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            // SOI
            write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
            // SOS marker (FF DA) with minimal 8-byte header (length = 8)
            write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00))
            // Entropy-coded scan data (escape any 0xFF if needed; test inputs avoid 0xFF)
            write(scanBytes)
            // EOI
            write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        }.toByteArray()

    private fun makeSyntheticJpegWithExif(scanBytes: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            // SOI
            write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
            // Embedded thumbnail JPEG inside APP1 (FF E1)
            val embeddedThumb = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x12, 0x34, 0xFF.toByte(), 0xD9.toByte())
            val app1Len = embeddedThumb.size + 2
            write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((app1Len shr 8) and 0xFF).toByte(), (app1Len and 0xFF).toByte()))
            write(embeddedThumb)
            // SOS marker
            write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00))
            write(scanBytes)
            // EOI
            write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        }.toByteArray()

    private class ChunkedInputStream(
        private val data: ByteArray,
        private val maxChunk: Int,
    ) : InputStream() {
        private var offset = 0

        override fun read(): Int {
            if (offset >= data.size) return -1
            return data[offset++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (offset >= data.size) return -1
            val count = minOf(len, maxChunk, data.size - offset)
            System.arraycopy(data, offset, b, off, count)
            offset += count
            return count
        }
    }
}
