package com.victormanuel.nozzlecast.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * Pure-Kotlin parser for MJPEG (`multipart/x-mixed-replace` or single/concatenated `image/jpeg`)
 * HTTP response streams. Zero `android.*` dependencies so `:core` stays JVM-testable.
 */
object MjpegStreamParser {
    const val MAX_FRAME_BYTES = 16 * 1024 * 1024
    const val MAX_HEADER_LINE_BYTES = 8 * 1024

    private const val READ_CHUNK_SIZE = 16 * 1024

    /**
     * Extracts the `boundary` parameter from a multipart `Content-Type` header.
     * Handles unquoted and double-quoted values, optional whitespace, and extra parameters.
     */
    fun extractBoundary(contentType: String?): String? {
        if (contentType.isNullOrBlank()) return null
        val parts = contentType.split(';')
        val mediaType = parts.firstOrNull()?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (!mediaType.startsWith("multipart/")) return null

        for (i in 1 until parts.size) {
            val param = parts[i].trim()
            val eqIndex = param.indexOf('=')
            if (eqIndex <= 0) continue
            val name = param.substring(0, eqIndex).trim().lowercase(Locale.ROOT)
            if (name != "boundary") continue
            var value = param.substring(eqIndex + 1).trim()
            if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
                value = value.substring(1, value.length - 1).trim()
            }
            return value.takeIf { it.isNotEmpty() }
        }
        return null
    }

    /**
     * Reads JPEG frames from [input] until EOF, closing multipart boundary, or coroutine
     * cancellation, invoking [onFrame] for each decoded JPEG byte payload.
     */
    suspend fun readFrames(
        input: InputStream,
        contentType: String?,
        maxFrameBytes: Int = MAX_FRAME_BYTES,
        onFrame: suspend (ByteArray) -> Unit,
    ) {
        val boundary = extractBoundary(contentType)
        val mediaType = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()

        when {
            boundary != null -> readMultipartFrames(input, boundary, maxFrameBytes, onFrame)
            mediaType.startsWith("image/jpeg") -> readSingleJpeg(input, maxFrameBytes, onFrame)
            else -> readFallbackJpegMarkers(input, maxFrameBytes, onFrame)
        }
    }

    private suspend fun readMultipartFrames(
        input: InputStream,
        rawBoundary: String,
        maxFrameBytes: Int,
        onFrame: suspend (ByteArray) -> Unit,
    ) {
        val bareBoundary = rawBoundary.removePrefix("--")
        if (bareBoundary.isEmpty()) return
        val wireBoundaryBytes = "--$bareBoundary".encodeToByteArray()
        val reader = BufferedByteReader(input)

        var atBoundary = false
        while (true) {
            currentCoroutineContext().ensureActive()

            if (!atBoundary) {
                val found = reader.seekBoundary(wireBoundaryBytes, maxScanBytes = maxFrameBytes)
                if (!found) return
            }
            atBoundary = false

            // After "--<bareBoundary>", check for optional extra "--" (if server sent "----frame")
            // or closing boundary "--" (e.g. "--frame--"), then consume remainder of boundary line.
            if (reader.consumeClosingOrSkipBoundaryLine(bareBoundary, rawBoundary)) {
                return
            }

            // Read part headers until blank line.
            var contentLength: Int? = null
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = reader.readLine(MAX_HEADER_LINE_BYTES) ?: return
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val headerName = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                    if (headerName == "content-length") {
                        val parsed = line.substring(colon + 1).trim().toIntOrNull()
                        if (parsed != null && parsed > 0) {
                            if (parsed > maxFrameBytes) {
                                throw IOException("MJPEG frame exceeded limit ($parsed > $maxFrameBytes)")
                            }
                            contentLength = parsed
                        }
                    }
                }
            }

            val frameBytes: ByteArray = if (contentLength != null) {
                val exact = reader.readExact(contentLength) ?: return
                exact
            } else {
                val (captured, hitBoundary) = reader.readUntilBoundary(wireBoundaryBytes, maxFrameBytes)
                atBoundary = hitBoundary
                val trimmed = trimBoundaryFramePadding(captured, rawBoundary, bareBoundary)
                if (trimmed == null) {
                    if (!hitBoundary) return
                    continue
                }
                trimmed
            }

            if (isJpeg(frameBytes)) {
                onFrame(frameBytes)
            }

            if (!atBoundary && contentLength == null) {
                return
            }
        }
    }

    private fun trimBoundaryFramePadding(
        raw: ByteArray,
        rawBoundary: String,
        bareBoundary: String,
    ): ByteArray? {
        var end = raw.size
        // If server sent an extra "--" prefix because header boundary had "--" (e.g. "----frame"),
        // those extra dashes may precede the wire boundary "--$bareBoundary".
        if (rawBoundary != bareBoundary && rawBoundary.startsWith("--")) {
            val extra = rawBoundary.length - bareBoundary.length
            if (end >= extra) {
                var allDashes = true
                for (i in (end - extra) until end) {
                    if (raw[i] != '-'.code.toByte()) {
                        allDashes = false
                        break
                    }
                }
                if (allDashes) {
                    end -= extra
                }
            }
        }
        // Strip a single trailing CRLF or LF before the boundary marker.
        if (end >= 2 && raw[end - 2] == '\r'.code.toByte() && raw[end - 1] == '\n'.code.toByte()) {
            end -= 2
        } else if (end >= 1 && raw[end - 1] == '\n'.code.toByte()) {
            end -= 1
        }
        if (end <= 0) return null
        return if (end == raw.size) raw else raw.copyOf(end)
    }

    private suspend fun readSingleJpeg(
        input: InputStream,
        maxFrameBytes: Int,
        onFrame: suspend (ByteArray) -> Unit,
    ) {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(READ_CHUNK_SIZE)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            if (out.size() + n > maxFrameBytes) {
                throw IOException("MJPEG frame exceeded limit")
            }
            out.write(buf, 0, n)
        }
        val bytes = out.toByteArray()
        if (isJpeg(bytes)) {
            onFrame(bytes)
        }
    }

    private suspend fun readFallbackJpegMarkers(
        input: InputStream,
        maxFrameBytes: Int,
        onFrame: suspend (ByteArray) -> Unit,
    ) {
        val stream = BufferedByteReader(input)
        while (true) {
            currentCoroutineContext().ensureActive()
            // Seek JPEG SOI (FF D8)
            if (!stream.seekJpegSoi()) return

            val frame = ByteArrayOutputStream()
            frame.write(0xFF)
            frame.write(0xD8)

            var complete = false
            var inEntropyScan = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inEntropyScan) {
                    val b1 = stream.readByte() ?: break
                    frame.write(b1)
                    if (frame.size() > maxFrameBytes) {
                        throw IOException("MJPEG frame exceeded limit")
                    }
                    if (b1 != 0xFF) continue
                    var marker = stream.readByte() ?: break
                    frame.write(marker)
                    while (marker == 0xFF) {
                        marker = stream.readByte() ?: break
                        frame.write(marker)
                    }
                    if (marker == 0xD9) { // EOI
                        complete = true
                        break
                    }
                    if (marker == 0x00 || marker == 0x01 || marker == 0xD8 || marker in 0xD0..0xD7) {
                        continue
                    }
                    // Marker with 2-byte length (APPn/COM/DQT/DHT/SOFn/SOS)
                    val lenHi = stream.readByte() ?: break
                    val lenLo = stream.readByte() ?: break
                    frame.write(lenHi)
                    frame.write(lenLo)
                    val segLen = ((lenHi shl 8) or lenLo) - 2
                    if (segLen < 0) {
                        throw IOException("Invalid JPEG segment length")
                    }
                    if (frame.size() + segLen > maxFrameBytes) {
                        throw IOException("MJPEG frame exceeded limit")
                    }
                    if (segLen > 0) {
                        val payload = stream.readExact(segLen) ?: break
                        frame.write(payload)
                    }
                    if (marker == 0xDA) { // SOS -> entropy-coded scan follows
                        inEntropyScan = true
                    }
                } else {
                    val b = stream.readByte() ?: break
                    frame.write(b)
                    if (frame.size() > maxFrameBytes) {
                        throw IOException("MJPEG frame exceeded limit")
                    }
                    if (b == 0xFF) {
                        var next = stream.readByte() ?: break
                        frame.write(next)
                        while (next == 0xFF) {
                            next = stream.readByte() ?: break
                            frame.write(next)
                        }
                        when {
                            next == 0xD9 -> {
                                complete = true
                                break
                            }
                            next == 0x00 || next in 0xD0..0xD7 -> {
                                // Byte-stuffed 0xFF or RSTn marker inside scan
                            }
                            else -> {
                                // Unexpected marker terminates entropy scan; exit scan mode and
                                // handle segment length if applicable.
                                inEntropyScan = false
                                val lenHi = stream.readByte() ?: break
                                val lenLo = stream.readByte() ?: break
                                frame.write(lenHi)
                                frame.write(lenLo)
                                val segLen = ((lenHi shl 8) or lenLo) - 2
                                if (segLen < 0) throw IOException("Invalid JPEG segment length")
                                if (frame.size() + segLen > maxFrameBytes) {
                                    throw IOException("MJPEG frame exceeded limit")
                                }
                                if (segLen > 0) {
                                    val payload = stream.readExact(segLen) ?: break
                                    frame.write(payload)
                                }
                                if (next == 0xDA) inEntropyScan = true
                            }
                        }
                    }
                }
            }

            if (complete) {
                val bytes = frame.toByteArray()
                if (isJpeg(bytes)) {
                    onFrame(bytes)
                }
            } else {
                return
            }
        }
    }

    private fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()

    private class BufferedByteReader(private val input: InputStream) {
        private var buf = ByteArray(READ_CHUNK_SIZE * 2)
        private var pos = 0
        private var limit = 0
        private var eof = false

        private fun compact() {
            if (pos > 0) {
                val remaining = limit - pos
                if (remaining > 0) {
                    System.arraycopy(buf, pos, buf, 0, remaining)
                }
                pos = 0
                limit = remaining
            }
        }

        private fun ensureCapacity(extra: Int) {
            if (limit + extra <= buf.size) return
            compact()
            if (limit + extra <= buf.size) return
            var newSize = buf.size * 2
            while (newSize < limit + extra) newSize *= 2
            buf = buf.copyOf(newSize)
        }

        private fun fillMore(): Boolean {
            if (eof) return false
            compact()
            ensureCapacity(READ_CHUNK_SIZE)
            val n = input.read(buf, limit, buf.size - limit)
            if (n < 0) {
                eof = true
                return false
            }
            limit += n
            return n > 0 || !eof
        }

        fun readByte(): Int? {
            while (pos >= limit) {
                if (!fillMore()) return null
            }
            return buf[pos++].toInt() and 0xFF
        }

        fun readExact(count: Int): ByteArray? {
            if (count == 0) return ByteArray(0)
            val out = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val available = limit - pos
                if (available > 0) {
                    val toCopy = minOf(available, count - offset)
                    System.arraycopy(buf, pos, out, offset, toCopy)
                    pos += toCopy
                    offset += toCopy
                } else {
                    if (!fillMore()) return null
                }
            }
            return out
        }

        fun readLine(maxBytes: Int): String? {
            val line = ByteArrayOutputStream()
            while (true) {
                val b = readByte() ?: return if (line.size() == 0) null else line.toString(Charsets.ISO_8859_1.name())
                if (b == '\n'.code) {
                    val bytes = line.toByteArray()
                    val len = if (bytes.isNotEmpty() && bytes[bytes.size - 1] == '\r'.code.toByte()) {
                        bytes.size - 1
                    } else {
                        bytes.size
                    }
                    return String(bytes, 0, len, Charsets.UTF_8)
                }
                if (line.size() >= maxBytes) {
                    throw IOException("MJPEG header line exceeded limit")
                }
                line.write(b)
            }
        }

        /**
         * Consumes the rest of the current boundary line after `--$bareBoundary` has been matched
         * and consumed. Returns true if the closing `--` suffix was seen.
         */
        fun consumeClosingOrSkipBoundaryLine(bareBoundary: String, rawBoundary: String): Boolean {
            // Check if the boundary itself started with "--" in the header (so server sent "----$bareBoundary")
            val restOfLine = readLine(MAX_HEADER_LINE_BYTES) ?: return true
            val trimmed = restOfLine.trim()
            if (trimmed == "--") return true
            if (trimmed.isEmpty()) return false
            // If rawBoundary had "--", server might send extra trailing dashes only on closing "--frame--"
            // Handle "----frame--" case: after "--frame", rest might start with bareBoundary if rawBoundary was "--frame"
            if (rawBoundary != bareBoundary && trimmed == "$bareBoundary--") return true
            if (trimmed.endsWith("--") && trimmed.removePrefix("--") == bareBoundary) return true
            return false
        }

        fun seekBoundary(boundary: ByteArray, maxScanBytes: Int): Boolean {
            var scanned = 0
            while (true) {
                val idx = indexOf(boundary, from = pos)
                if (idx >= 0) {
                    scanned += idx - pos
                    if (scanned > maxScanBytes) {
                        throw IOException("MJPEG boundary search exceeded limit")
                    }
                    pos = idx + boundary.size
                    return true
                }
                val safeKeep = boundary.size - 1
                val available = limit - pos
                if (available > safeKeep) {
                    val drop = available - safeKeep
                    scanned += drop
                    if (scanned > maxScanBytes) {
                        throw IOException("MJPEG boundary search exceeded limit")
                    }
                    pos += drop
                }
                if (!fillMore()) return false
            }
        }

        fun readUntilBoundary(boundary: ByteArray, maxFrameBytes: Int): Pair<ByteArray, Boolean> {
            val out = ByteArrayOutputStream()
            while (true) {
                val idx = indexOf(boundary, from = pos)
                if (idx >= 0) {
                    val take = idx - pos
                    if (out.size() + take > maxFrameBytes) {
                        throw IOException("MJPEG frame exceeded limit")
                    }
                    if (take > 0) {
                        out.write(buf, pos, take)
                    }
                    pos = idx + boundary.size
                    return out.toByteArray() to true
                }
                val safeKeep = boundary.size - 1
                val available = limit - pos
                if (available > safeKeep) {
                    val take = available - safeKeep
                    if (out.size() + take > maxFrameBytes) {
                        throw IOException("MJPEG frame exceeded limit")
                    }
                    out.write(buf, pos, take)
                    pos += take
                }
                if (!fillMore()) {
                    val remaining = limit - pos
                    if (remaining > 0) {
                        if (out.size() + remaining > maxFrameBytes) {
                            throw IOException("MJPEG frame exceeded limit")
                        }
                        out.write(buf, pos, remaining)
                        pos = limit
                    }
                    return out.toByteArray() to false
                }
            }
        }

        fun seekJpegSoi(): Boolean {
            var prevWasFf = false
            while (true) {
                val b = readByte() ?: return false
                if (prevWasFf && b == 0xD8) {
                    return true
                }
                prevWasFf = (b == 0xFF)
            }
        }

        private fun indexOf(needle: ByteArray, from: Int): Int {
            val maxStart = limit - needle.size
            if (maxStart < from) return -1
            val first = needle[0]
            var i = from
            while (i <= maxStart) {
                if (buf[i] == first) {
                    var matched = true
                    var j = 1
                    while (j < needle.size) {
                        if (buf[i + j] != needle[j]) {
                            matched = false
                            break
                        }
                        j++
                    }
                    if (matched) return i
                }
                i++
            }
            return -1
        }
    }
}
