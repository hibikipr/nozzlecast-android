package com.victormanuel.nozzlecast.core.scan

import com.victormanuel.nozzlecast.core.model.MaterialFamily
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class BambuRfidTagData(
    val tagUid: String,
    val trayUuid: String? = null,
    val materialId: String = "",
    val variantId: String = "",
    val filamentType: String = "",
    val detailedFilamentType: String = "",
    val colorRgba: String = "808080FF",
    val extraColorHexes: List<String> = emptyList(),
    val spoolWeightGrams: Int = 1000,
    val filamentDiameterMm: Float = 1.75f,
    val minHotendTempC: Int? = null,
    val maxHotendTempC: Int? = null,
    val bedTempC: Int? = null,
    val dryingTempC: Int? = null,
    val dryingTimeHours: Int? = null,
) {
    fun toScannedResult(): ScannedResult {
        val baseMaterial = filamentType.trim().ifEmpty { "PLA" }
        val canonicalMaterial = BambuddyMaterials.canonical(baseMaterial)
        val detailed = detailedFilamentType.trim()
        val strippedSubtype = if (detailed.isNotEmpty()) {
            MaterialFamily.strippingMaterialToken(baseMaterial, detailed)
                .replace(Regex("""\s+"""), " ")
                .trim { it.isWhitespace() || it == '-' }
                .takeIf { it.isNotEmpty() && !it.equals(canonicalMaterial, ignoreCase = true) }
        } else {
            null
        }
        val cleanColorHex = "#" + colorRgba.take(6).uppercase(Locale.ROOT).ifEmpty { "808080" }
        val inferredEffect = FilamentLabelReader.effect(detailed)
            ?: if (extraColorHexes.size >= 2) "dual-color" else null

        return ScannedResult(
            material = canonicalMaterial,
            colorName = detailed.ifEmpty { canonicalMaterial },
            colorHex = cleanColorHex,
            brand = "Bambu Lab",
            netWeightGrams = spoolWeightGrams.takeIf { it > 0 } ?: 1000,
            subtype = strippedSubtype,
            effectType = inferredEffect,
            extraColorHexes = extraColorHexes,
            nozzleTempMin = minHotendTempC?.takeIf { it > 0 },
            nozzleTempMax = maxHotendTempC?.takeIf { it > 0 },
            matchedCode = materialId.takeIf { it.isNotEmpty() },
            matchedCodeIsSku = materialId.isNotEmpty(),
            tagUid = tagUid,
            trayUuid = trayUuid,
            slicerFilament = materialId.takeIf { it.isNotEmpty() },
            // Bambuddy names Bambu presets "Bambu PLA Metal"; the tag only says "PLA Metal".
            slicerFilamentName = detailed.takeIf { it.isNotEmpty() }?.let { "Bambu $it" },
        )
    }
}

object BambuRfidParser {
    private const val SECTOR_COUNT = 16
    private const val KEY_BYTES = 6

    private val MASTER_SALT = byteArrayOf(
        0x9a.toByte(), 0x75, 0x9c.toByte(), 0xf2.toByte(),
        0xc4.toByte(), 0xf7.toByte(), 0xca.toByte(), 0xff.toByte(),
        0x22, 0x2c, 0xb9.toByte(), 0x76,
        0x9b.toByte(), 0x41, 0xbc.toByte(), 0x96.toByte(),
    )

    private val HKDF_CONTEXT = "RFID-A\u0000".toByteArray(Charsets.US_ASCII)

    /**
     * Derives the 16 6-byte MIFARE Classic Key A keys from a tag's UID using Bambu's HKDF-SHA256
     * scheme (`salt = MASTER_SALT`, `info = "RFID-A\0"`, `L = 96` bytes).
     */
    fun deriveSectorKeys(uidBytes: ByteArray): List<ByteArray> {
        val prk = hmacSha256(key = MASTER_SALT, data = uidBytes)
        val totalBytesNeeded = SECTOR_COUNT * KEY_BYTES
        val okm = ByteArray(totalBytesNeeded)
        var tPrev = ByteArray(0)
        var offset = 0
        var counter: Byte = 1

        while (offset < totalBytesNeeded) {
            val input = ByteArray(tPrev.size + HKDF_CONTEXT.size + 1)
            System.arraycopy(tPrev, 0, input, 0, tPrev.size)
            System.arraycopy(HKDF_CONTEXT, 0, input, tPrev.size, HKDF_CONTEXT.size)
            input[input.size - 1] = counter
            tPrev = hmacSha256(key = prk, data = input)
            val copyLen = minOf(tPrev.size, totalBytesNeeded - offset)
            System.arraycopy(tPrev, 0, okm, offset, copyLen)
            offset += copyLen
            counter++
        }

        return List(SECTOR_COUNT) { sector ->
            okm.copyOfRange(sector * KEY_BYTES, (sector + 1) * KEY_BYTES)
        }
    }

    fun parseBlocks(
        uidBytes: ByteArray,
        blocks: Map<Int, ByteArray>,
    ): BambuRfidTagData? {
        val block1 = blocks[1]?.takeIf { it.size >= 16 } ?: return null
        val block2 = blocks[2]?.takeIf { it.size >= 16 } ?: return null
        val block4 = blocks[4]?.takeIf { it.size >= 16 } ?: return null
        val block5 = blocks[5]?.takeIf { it.size >= 16 } ?: return null

        val filamentType = asciiString(block2)
        val detailedFilamentType = asciiString(block4)
        val materialId = asciiString(block1, 8, 16)
        if (filamentType.isEmpty() && detailedFilamentType.isEmpty() && materialId.isEmpty()) {
            return null
        }

        val variantId = asciiString(block1, 0, 8)
        val colorRgba = toHex(block5, 0, 4).ifEmpty { "808080FF" }
        val spoolWeightGrams = leUint16(block5, 4)
        val filamentDiameterMm = leFloat32(block5, 8)

        val block6 = blocks[6]?.takeIf { it.size >= 12 }
        val dryingTempC = block6?.let { leUint16(it, 0) }?.takeIf { it > 0 }
        val dryingTimeHours = block6?.let { leUint16(it, 2) }?.takeIf { it > 0 }
        val bedTempC = block6?.let { leUint16(it, 6) }?.takeIf { it > 0 }
        val maxHotendTempC = block6?.let { leUint16(it, 8) }?.takeIf { it > 0 }
        val minHotendTempC = block6?.let { leUint16(it, 10) }?.takeIf { it > 0 }

        val trayUuid = blocks[9]?.takeIf { it.size >= 16 && it.any { b -> b != 0.toByte() } }
            ?.let { toHex(it, 0, 16) }

        val extraColorHexes = extractExtraColors(colorRgba, blocks[16])

        return BambuRfidTagData(
            tagUid = toHex(uidBytes, 0, uidBytes.size),
            trayUuid = trayUuid,
            materialId = materialId,
            variantId = variantId,
            filamentType = filamentType,
            detailedFilamentType = detailedFilamentType,
            colorRgba = colorRgba,
            extraColorHexes = extraColorHexes,
            spoolWeightGrams = spoolWeightGrams,
            filamentDiameterMm = filamentDiameterMm,
            minHotendTempC = minHotendTempC,
            maxHotendTempC = maxHotendTempC,
            bedTempC = bedTempC,
            dryingTempC = dryingTempC,
            dryingTimeHours = dryingTimeHours,
        )
    }

    fun formatUid(uidBytes: ByteArray): String = toHex(uidBytes, 0, uidBytes.size)

    fun sampleDemoBambuTag(): BambuRfidTagData = BambuRfidTagData(
        tagUid = "04A39B2E",
        trayUuid = "7E94D1A2001B4F309C112A8B05E14410",
        materialId = "GFA01",
        variantId = "A01-K0",
        filamentType = "PLA",
        detailedFilamentType = "PLA Matte Charcoal",
        colorRgba = "1E1E1EFF",
        spoolWeightGrams = 1000,
        filamentDiameterMm = 1.75f,
        minHotendTempC = 190,
        maxHotendTempC = 230,
        bedTempC = 55,
        dryingTempC = 55,
        dryingTimeHours = 8,
    )

    private fun extractExtraColors(primaryRgba: String, block16: ByteArray?): List<String> {
        if (block16 == null || block16.size < 8) return emptyList()
        if (block16[0] != 0x02.toByte() || block16[1] != 0x00.toByte()) return emptyList()
        val colorCount = leUint16(block16, 2)
        if (colorCount < 2) return emptyList()

        // Second color in block 16 bytes 4..7 is stored byte-reversed (ABGR -> RGBA).
        val reversedSecond = byteArrayOf(block16[7], block16[6], block16[5], block16[4])
        val secondRgb = toHex(reversedSecond, 0, 3)
        val firstRgb = primaryRgba.take(6).uppercase(Locale.ROOT)
        return if (firstRgb.length == 6 && secondRgb.length == 6) {
            listOf(firstRgb, secondRgb)
        } else {
            emptyList()
        }
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun asciiString(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): String {
        val sb = StringBuilder(to - from)
        for (i in from until minOf(to, bytes.size)) {
            val ch = bytes[i].toInt() and 0xFF
            if (ch == 0) continue
            sb.append(if (ch in 0x20..0x7E) ch.toChar() else ' ')
        }
        return sb.toString().trim()
    }

    private fun leUint16(bytes: ByteArray, offset: Int): Int {
        if (offset + 1 >= bytes.size) return 0
        val lo = bytes[offset].toInt() and 0xFF
        val hi = bytes[offset + 1].toInt() and 0xFF
        return lo or (hi shl 8)
    }

    private fun leFloat32(bytes: ByteArray, offset: Int): Float {
        if (offset + 3 >= bytes.size) return 1.75f
        return ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).float
    }

    private fun toHex(bytes: ByteArray, from: Int, to: Int): String {
        val sb = StringBuilder((to - from) * 2)
        for (i in from until minOf(to, bytes.size)) {
            sb.append("%02X".format(bytes[i]))
        }
        return sb.toString()
    }
}
