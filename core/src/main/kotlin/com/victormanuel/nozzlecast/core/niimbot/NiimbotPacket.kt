package com.victormanuel.nozzlecast.core.niimbot

// Ported from niimbluelib by MultiMote (MIT License), https://github.com/MultiMote/niimbluelib
// src/packets/packet.ts (NiimbotPacket.toBytes / fromBytes) and the defragmentation in
// src/client/abstract_client.ts + src/packets/packet_parser.ts (parsePacketBundle).
// Kotlin port of the iOS app's NiimbotPacket.swift.

/** Errors thrown by the NIIMBOT protocol layer and print session. */
sealed class NiimbotError(message: String) : Exception(message) {
    /** Bytes are not a well-formed `55 55 CMD LEN DATA CHK AA AA` frame. */
    class MalformedPacket(reason: String) : NiimbotError("Malformed NIIMBOT packet: $reason")

    /** Packet payload longer than the 8-bit length field allows (255 bytes). */
    class PacketTooLarge(size: Int) : NiimbotError("NIIMBOT packet data too large ($size > 255)")

    /** A builder argument is out of range (row number, repeat count, copies, ...). */
    class InvalidArgument(reason: String) : NiimbotError("Invalid argument: $reason")

    /** A response packet had an unexpected shape. */
    class UnexpectedResponse(reason: String) : NiimbotError("Unexpected printer response: $reason")

    /** No expected response to [command] arrived in time. */
    class Timeout(val command: Int) : NiimbotError("Timeout waiting for response to 0x" + NiimbotHex.byte(command))

    /** The printer reported an error (In_PrintError packet or nonzero PrintStatus error byte). */
    class Printer(val code: NiimbotPrinterErrorCode) : NiimbotError("Printer error: $code")

    /** The printer answered [command] with In_NotSupported (0x00). */
    class NotSupported(val command: Int) : NiimbotError("Command 0x" + NiimbotHex.byte(command) + " not supported by printer")

    /** Status polling ran longer than the poll limit. */
    class PrintTimeout(val pagesPrinted: Int, val totalPages: Int) :
        NiimbotError("Print did not finish ($pagesPrinted/$totalPages pages)")

    /** Another request or print is already running on this session. */
    class Busy : NiimbotError("Printer session is busy")
}

/** Hex formatting used by traces and error messages. */
object NiimbotHex {
    private const val DIGITS = "0123456789abcdef"

    fun byte(value: Int): String = "${DIGITS[(value shr 4) and 0xF]}${DIGITS[value and 0xF]}"

    /** `[0x55, 0x55, 0xC1]` -> `"55 55 c1"`. */
    fun string(bytes: ByteArray): String = bytes.joinToString(" ") { byte(it.toInt() and 0xFF) }

    /** Parses `"55 55 c1"`, `"5555c1"` and mixed spacing/case. Returns null on odd length or bad digit. */
    fun bytes(text: String): ByteArray? {
        val out = ArrayList<Byte>()
        var pending = -1
        for (ch in text) {
            val nibble = when (ch) {
                in '0'..'9' -> ch - '0'
                in 'a'..'f' -> ch - 'a' + 10
                in 'A'..'F' -> ch - 'A' + 10
                ' ', '\n', '\t', '\r', ':' -> continue
                else -> return null
            }
            if (pending >= 0) {
                out.add(((pending shl 4) or nibble).toByte())
                pending = -1
            } else {
                pending = nibble
            }
        }
        return if (pending >= 0) null else out.toByteArray()
    }
}

/**
 * One NIIMBOT frame: `55 55 CMD LEN DATA... CHK AA AA`, CHK = XOR of CMD, LEN and every DATA byte.
 * [data] must be at most 255 bytes; builders guard this and throw [NiimbotError.PacketTooLarge].
 */
class NiimbotPacket(val command: Int, val data: ByteArray) {
    val checksum: Int
        get() {
            var value = command xor (data.size and 0xFF)
            for (b in data) value = value xor (b.toInt() and 0xFF)
            return value and 0xFF
        }

    /** Throws [NiimbotError.PacketTooLarge] if [data] does not fit the 8-bit length field. */
    fun validate() {
        if (data.size > MAX_DATA_LENGTH) throw NiimbotError.PacketTooLarge(data.size)
    }

    /** Wire bytes. The Connect command (0xC1) gets an extra leading 0x03 byte, as the reference does. */
    fun bytes(): ByteArray {
        validate()
        val out = ArrayList<Byte>(data.size + OVERHEAD + 1)
        if (command == NiimbotCommand.CONNECT) out.add(0x03)
        out.add(0x55)
        out.add(0x55)
        out.add(command.toByte())
        out.add(data.size.toByte())
        for (b in data) out.add(b)
        out.add(checksum.toByte())
        out.add(0xAA.toByte())
        out.add(0xAA.toByte())
        return out.toByteArray()
    }

    override fun equals(other: Any?): Boolean =
        other is NiimbotPacket && other.command == command && other.data.contentEquals(data)

    override fun hashCode(): Int = 31 * command + data.contentHashCode()

    override fun toString(): String =
        if (data.size > MAX_DATA_LENGTH) "invalid packet 0x${NiimbotHex.byte(command)} (${data.size} data bytes)"
        else NiimbotHex.string(bytes())

    companion object {
        /** head(2) + cmd + len + checksum + tail(2) */
        const val OVERHEAD = 7
        const val MAX_DATA_LENGTH = 255

        /** Decodes exactly one frame (no trailing bytes). A leading 0x03 before a Connect frame is accepted. */
        fun decode(bytes: ByteArray): NiimbotPacket {
            var frame = bytes
            if (frame.size >= 3 && frame[0] == 0x03.toByte() && frame[1] == 0x55.toByte() && frame[2] == 0x55.toByte()) {
                frame = frame.copyOfRange(1, frame.size)
            }
            if (frame.size < OVERHEAD) throw NiimbotError.MalformedPacket("too short (${frame.size} bytes)")
            if (frame[0] != 0x55.toByte() || frame[1] != 0x55.toByte()) throw NiimbotError.MalformedPacket("invalid head")
            val command = frame[2].toInt() and 0xFF
            val length = frame[3].toInt() and 0xFF
            if (frame.size != OVERHEAD + length) {
                throw NiimbotError.MalformedPacket("size ${frame.size} does not match length byte $length")
            }
            val data = frame.copyOfRange(4, 4 + length)
            val checksumByte = frame[4 + length].toInt() and 0xFF
            if (frame[5 + length] != 0xAA.toByte() || frame[6 + length] != 0xAA.toByte()) {
                throw NiimbotError.MalformedPacket("invalid tail")
            }
            val packet = NiimbotPacket(command, data)
            if (packet.checksum != checksumByte) throw NiimbotError.MalformedPacket("bad checksum")
            return packet
        }
    }
}

/**
 * Reassembles frames from BLE notification chunks.
 *
 * A chunk may hold part of a frame or several frames. Bytes before a `55 55` head are dropped, and a
 * candidate frame whose tail or checksum is wrong is discarded one byte at a time so the assembler
 * resynchronises on the next `55 55`. Incomplete frames are kept until more bytes arrive, unless a
 * complete valid frame already follows them in the buffer (then the incomplete head is garbage).
 */
class NiimbotPacketAssembler {
    private var buffer = ArrayList<Byte>()

    /** Total number of bytes discarded as garbage since creation. */
    var droppedByteCount = 0
        private set

    /** Bytes waiting for the rest of a frame. */
    val pendingByteCount: Int get() = buffer.size

    fun reset() {
        droppedByteCount += buffer.size
        buffer.clear()
    }

    fun feed(chunk: ByteArray): List<NiimbotPacket> {
        for (b in chunk) buffer.add(b)
        val packets = ArrayList<NiimbotPacket>()
        var start = 0

        while (true) {
            // Resync: advance to the next 55 55.
            while (start < buffer.size) {
                if (buffer[start] == 0x55.toByte()) {
                    if (start + 1 >= buffer.size) break // a lone trailing 0x55 may be half a head
                    if (buffer[start + 1] == 0x55.toByte()) break
                }
                start += 1
                droppedByteCount += 1
            }

            val available = buffer.size - start
            if (available < 4) break
            val length = buffer[start + 3].toInt() and 0xFF
            val total = NiimbotPacket.OVERHEAD + length
            if (available < total) {
                // A corrupted length byte must not stall the stream: if a complete, valid frame
                // starts later in the buffer, treat this candidate head as garbage.
                val next = nextValidFrameStart(start)
                if (next != null) {
                    droppedByteCount += next - start
                    start = next
                    continue
                }
                break
            }

            val frame = ByteArray(total) { buffer[start + it] }
            val packet = try {
                NiimbotPacket.decode(frame)
            } catch (_: NiimbotError) {
                null
            }
            if (packet != null) {
                packets.add(packet)
                start += total
            } else {
                start += 1
                droppedByteCount += 1
            }
        }

        if (start > 0) {
            buffer = ArrayList(buffer.subList(start, buffer.size))
        }
        return packets
    }

    private fun nextValidFrameStart(start: Int): Int? {
        var position = start + 1
        while (position + NiimbotPacket.OVERHEAD <= buffer.size) {
            if (buffer[position] == 0x55.toByte() && buffer[position + 1] == 0x55.toByte()) {
                val length = buffer[position + 3].toInt() and 0xFF
                val total = NiimbotPacket.OVERHEAD + length
                if (position + total <= buffer.size) {
                    val frame = ByteArray(total) { buffer[position + it] }
                    val ok = try {
                        NiimbotPacket.decode(frame)
                        true
                    } catch (_: NiimbotError) {
                        false
                    }
                    if (ok) return position
                }
            }
            position += 1
        }
        return null
    }
}
