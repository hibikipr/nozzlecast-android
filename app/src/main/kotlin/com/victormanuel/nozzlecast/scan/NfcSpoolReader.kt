package com.victormanuel.nozzlecast.scan

import android.nfc.Tag
import android.nfc.tech.MifareClassic
import com.victormanuel.nozzlecast.core.scan.BambuRfidParser
import com.victormanuel.nozzlecast.core.scan.BambuRfidTagData

sealed interface NfcReadOutcome {
    data class BambuTag(val data: BambuRfidTagData) : NfcReadOutcome
    data class GenericTag(val tagUid: String, val note: String? = null) : NfcReadOutcome
    data class Error(val message: String) : NfcReadOutcome
}

object NfcSpoolReader {
    private val TARGET_BLOCKS = listOf(1, 2, 4, 5, 6, 9, 16)

    fun readTag(tag: Tag): NfcReadOutcome {
        val uidBytes = tag.id
        if (uidBytes == null || uidBytes.isEmpty()) {
            return NfcReadOutcome.Error("NFC tag has no readable UID.")
        }
        val uidHex = BambuRfidParser.formatUid(uidBytes)
        val mifare = MifareClassic.get(tag)
            ?: return NfcReadOutcome.GenericTag(
                tagUid = uidHex,
                note = "MIFARE Classic is unavailable for this tag or device; linking UID only.",
            )

        return try {
            mifare.connect()
            val keys = BambuRfidParser.deriveSectorKeys(uidBytes)
            val blocks = mutableMapOf<Int, ByteArray>()
            val authedSectors = mutableMapOf<Int, Boolean>()

            for (blockIndex in TARGET_BLOCKS) {
                val sector = mifare.blockToSector(blockIndex)
                if (sector !in keys.indices) continue
                val authed = authedSectors.getOrPut(sector) {
                    mifare.authenticateSectorWithKeyA(sector, keys[sector])
                }
                if (authed) {
                    runCatching { mifare.readBlock(blockIndex) }
                        .getOrNull()
                        ?.let { blocks[blockIndex] = it }
                }
            }

            val parsed = BambuRfidParser.parseBlocks(uidBytes, blocks)
            if (parsed != null) {
                NfcReadOutcome.BambuTag(parsed)
            } else {
                NfcReadOutcome.GenericTag(
                    tagUid = uidHex,
                    note = "Tag is not a formatted Bambu spool tag; captured UID only.",
                )
            }
        } catch (t: Throwable) {
            NfcReadOutcome.GenericTag(
                tagUid = uidHex,
                note = t.message ?: "Couldn't read tag blocks; captured UID only.",
            )
        } finally {
            runCatching { mifare.close() }
        }
    }
}
