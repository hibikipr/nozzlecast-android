package com.victormanuel.nozzlecast.core.katasymbol

import com.victormanuel.nozzlecast.core.niimbot.LabelBitmap

/** 64-bit FNV-1a, to compare long byte strings with vectors made by the reference implementation. */
fun fnv(bytes: ByteArray): String {
    var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    for (b in bytes) {
        h = h xor (b.toLong() and 0xFF)
        h *= 0x100000001b3L
    }
    return "%016x".format(h)
}

fun hexString(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

/** The same pseudo-random generator the vector script uses. */
class VectorRandom(private var seed: Long) {
    fun next(): Int {
        seed = (seed * 1_103_515_245L + 12345L) and 0x7fff_ffffL
        return seed.toInt()
    }
}

fun lzmaInput(name: String): ByteArray {
    fun make(n: Int, f: (Int) -> Int) = ByteArray(n) { f(it).toByte() }
    return when (name) {
        "one" -> byteArrayOf(0x41)
        "three" -> make(3) { it + 7 }
        "zeros4000" -> make(4000) { 0 }
        "pattern4000" -> make(4000) { i -> if (i >= 14 && (i - 14) % 12 < 6) (i * 7) shr 3 else 0 }
        "sparse4000" -> VectorRandom(12345).let { r -> make(4000) { if (r.next() % 7 == 0) r.next() else 0 } }
        "noise777" -> VectorRandom(999).let { r -> make(777) { r.next() } }
        "abc300" -> make(300) { 97 + (it % 3) }
        "far4000" -> {
            val r = VectorRandom(4242)
            val b = ArrayList<Byte>()
            repeat(3000) { b.add((r.next() and 0xff).toByte()) }
            for (i in 3000 until 4000) b.add(b[i - 3000 + 5])
            b.toByteArray()
        }
        "mixed4000" -> VectorRandom(77).let { r -> make(4000) { i -> if (i % 97 < 40) i * 31 else if (r.next() % 5 == 0) r.next() else 0 } }
        else -> error("unknown input $name")
    }
}

/** The synthetic bitmap the encoder vector script drew. */
fun syntheticBitmap(w: Int, h: Int): LabelBitmap {
    val b = LabelBitmap(w, h)
    for (y in 0 until h) for (x in 0 until w) if ((x * 7 + y * 3) % 11 < 4 || x == 20 || y == 5) b[x, y] = true
    return b
}
