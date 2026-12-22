package com.victormanuel.nozzlecast.core.katasymbol

/**
 * The LZMA stream a KATASYMBOL / Supvan printer expects for every print buffer.
 *
 * The firmware takes the plain `.lzma` ("LZMA-alone") layout: a 13-byte header (property byte, 8 KB
 * dictionary, the uncompressed size) followed by a range-coded body with no end marker. The Supvan apps
 * and the reference web driver (khromov/supvan-katasymbol-printer-web-ui, MIT) get there with a modified
 * LZMA-JS. This is a small independent encoder for the same stream layout (lc 3, lp 0, pb 2, dictionary
 * 8192): literals, matches and "repeat last distance" matches, found with a hash chain. It compresses a
 * little less than LZMA-JS's optimal parser; the printer only has to decode it. Output is deterministic.
 * Kotlin port of the iOS app's KatasymbolLZMA.swift.
 */
object KatasymbolLZMA {
    const val DICTIONARY_SIZE = 8192

    fun compress(data: ByteArray): ByteArray = Encoder(data).run()

    // Probability model layout (one flat array; every slot starts at 1024).
    private const val IS_MATCH = 0 // 12 states x 16 pos states
    private const val IS_REP = 192
    private const val IS_REP_G0 = 204
    private const val IS_REP0_LONG = 216 // 12 x 16
    private const val POS_SLOT = 408 // 4 length classes x 64
    private const val POS_SPECIAL = 664
    private const val ALIGN = 779
    private const val LEN_CHOICE = 795 // 2 choice bits, 16x8 low, 16x8 mid, 256 high: 514 slots
    private const val REP_LEN = 1309
    private const val LITERAL = 1823 // 0x300 << (lc + lp)
    private const val TOTAL = 1823 + 0x300 * 8

    private const val LC = 3
    private const val PB = 2

    private class Encoder(private val data: ByteArray) {
        private val out = java.io.ByteArrayOutputStream()
        private var low = 0L
        private var range = 0xFFFF_FFFFL
        private var cache = 0
        private var cacheSize = 1
        private val probs = IntArray(TOTAL) { 1024 }

        private fun d(i: Int) = data[i].toInt() and 0xFF

        private fun shiftLow() {
            if (low < 0xFF00_0000L || low >= 0x1_0000_0000L) {
                val carry = (low shr 32).toInt()
                var temp = cache
                do {
                    out.write((temp + carry) and 0xFF)
                    temp = 0xFF
                    cacheSize--
                } while (cacheSize != 0)
                cache = ((low shr 24) and 0xFF).toInt()
            }
            cacheSize++
            low = (low and 0x00FF_FFFFL) shl 8
        }

        private fun normalize() {
            while (range < 0x0100_0000L) {
                range = (range shl 8) and 0xFFFF_FFFFL
                shiftLow()
            }
        }

        private fun bit(index: Int, value: Int) {
            val p = probs[index]
            val bound = (range ushr 11) * p
            if (value == 0) {
                range = bound
                probs[index] = p + ((2048 - p) shr 5)
            } else {
                low += bound
                range -= bound
                probs[index] = p - (p shr 5)
            }
            normalize()
        }

        private fun direct(value: Int, bits: Int) {
            for (i in bits - 1 downTo 0) {
                range = range ushr 1
                if ((value shr i) and 1 == 1) low += range
                normalize()
            }
        }

        private fun tree(offset: Int, bits: Int, symbol: Int) {
            var m = 1
            for (i in bits - 1 downTo 0) {
                val b = (symbol shr i) and 1
                bit(offset + m, b)
                m = (m shl 1) or b
            }
        }

        private fun reverseTree(offset: Int, bits: Int, symbol: Int) {
            var m = 1
            var s = symbol
            repeat(bits) {
                val b = s and 1
                s = s shr 1
                bit(offset + m, b)
                m = (m shl 1) or b
            }
        }

        private fun length(base: Int, rawLength: Int, posState: Int) {
            val len = rawLength - 2
            if (len < 8) {
                bit(base, 0)
                tree(base + 2 + posState * 8, 3, len)
            } else if (len < 16) {
                bit(base, 1)
                bit(base + 1, 0)
                tree(base + 130 + posState * 8, 3, len - 8)
            } else {
                bit(base, 1)
                bit(base + 1, 1)
                tree(base + 258, 8, len - 16)
            }
        }

        private fun slotForDistance(dist: Int): Int {
            if (dist < 4) return dist
            val n = 31 - Integer.numberOfLeadingZeros(dist)
            return 2 * n + ((dist shr (n - 1)) and 1)
        }

        private fun matchLength(a: Int, b: Int, limit: Int): Int {
            var l = 0
            while (l < limit && data[a + l] == data[b + l]) l++
            return l
        }

        private fun hash(i: Int): Int = ((d(i) shl 4) xor (d(i + 1) shl 2) xor d(i + 2) xor (d(i + 1) shl 8)) and 0xFFF

        fun run(): ByteArray {
            val n = data.size
            out.write((PB * 5 + 0) * 9 + LC)
            for (i in 0 until 4) out.write((DICTIONARY_SIZE shr (8 * i)) and 0xFF)
            for (i in 0 until 8) out.write(if (i < 4) (n shr (8 * i)) and 0xFF else 0)

            var state = 0
            var rep0 = 0
            val head = IntArray(1 shl 12) { -1 }
            val prev = IntArray(maxOf(n, 1)) { -1 }

            var pos = 0
            while (pos < n) {
                val posState = pos and 3
                val maxLen = minOf(273, n - pos)

                var repLen = 0
                if (pos > rep0) repLen = matchLength(pos, pos - rep0 - 1, maxLen)

                var bestLen = 0
                var bestDist = 0
                if (maxLen >= 3) {
                    var cand = head[hash(pos)]
                    var tries = 0
                    while (cand >= 0 && tries < 64 && pos - cand <= DICTIONARY_SIZE) {
                        tries++
                        val l = matchLength(pos, cand, maxLen)
                        if (l > bestLen) {
                            bestLen = l
                            bestDist = pos - cand - 1
                            if (l == maxLen) break
                        }
                        cand = prev[cand]
                    }
                }

                var len = 1
                if (repLen >= 2 && repLen + 1 >= bestLen) {
                    len = repLen
                    bit(IS_MATCH + (state shl 4) + posState, 1)
                    bit(IS_REP + state, 1)
                    bit(IS_REP_G0 + state, 0)
                    bit(IS_REP0_LONG + (state shl 4) + posState, 1)
                    length(REP_LEN, len, posState)
                    state = if (state < 7) 8 else 11
                } else if (bestLen >= 3 && !(bestLen == 3 && bestDist >= 2048)) {
                    len = bestLen
                    bit(IS_MATCH + (state shl 4) + posState, 1)
                    bit(IS_REP + state, 0)
                    length(LEN_CHOICE, len, posState)
                    val lengthClass = minOf(len - 2, 3)
                    val slot = slotForDistance(bestDist)
                    tree(POS_SLOT + lengthClass * 64, 6, slot)
                    if (slot >= 4) {
                        val footerBits = (slot shr 1) - 1
                        val base = (2 or (slot and 1)) shl footerBits
                        val reduced = bestDist - base
                        if (slot < 14) {
                            reverseTree(POS_SPECIAL + base - slot - 1, footerBits, reduced)
                        } else {
                            direct(reduced shr 4, footerBits - 4)
                            reverseTree(ALIGN, 4, reduced and 15)
                        }
                    }
                    rep0 = bestDist
                    state = if (state < 7) 7 else 10
                } else {
                    bit(IS_MATCH + (state shl 4) + posState, 0)
                    val prevByte = if (pos > 0) d(pos - 1) else 0
                    val base = LITERAL + 0x300 * (prevByte shr (8 - LC))
                    val symbol = d(pos)
                    if (state < 7) {
                        tree(base, 8, symbol)
                    } else {
                        val matchByte = d(pos - rep0 - 1)
                        var matchMode = true
                        var context = 1
                        for (i in 7 downTo 0) {
                            val b = (symbol shr i) and 1
                            var index = context
                            if (matchMode) {
                                val mb = (matchByte shr i) and 1
                                index += (1 + mb) shl 8
                                matchMode = mb == b
                            }
                            bit(base + index, b)
                            context = (context shl 1) or b
                        }
                    }
                    state = if (state < 4) 0 else if (state < 10) state - 3 else state - 6
                }

                for (k in 0 until len) {
                    val at = pos + k
                    if (at + 2 < n) {
                        val h = hash(at)
                        prev[at] = head[h]
                        head[h] = at
                    }
                }
                pos += len
            }
            repeat(5) { shiftLow() }
            return out.toByteArray()
        }
    }
}
