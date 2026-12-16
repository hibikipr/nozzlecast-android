package com.victormanuel.nozzlecast.scan

import android.content.Context
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.MifareClassic
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.scan.BambuRfidParser
import com.victormanuel.nozzlecast.core.scan.BambuRfidTagData
import java.io.IOException

sealed interface NfcReadOutcome {
    data class BambuTag(val data: BambuRfidTagData) : NfcReadOutcome
    data class GenericTag(val tagUid: String, val note: String? = null) : NfcReadOutcome
    data class Error(val message: String) : NfcReadOutcome
}

object NfcSpoolReader {
    private val TARGET_BLOCKS = listOf(1, 2, 4, 5, 6, 9, 16)
    private const val READ_ATTEMPTS = 3
    private const val RETRY_DELAY_MS = 150L

    fun readTag(context: Context, tag: Tag): NfcReadOutcome {
        val uidBytes = tag.id
        if (uidBytes == null || uidBytes.isEmpty()) {
            return NfcReadOutcome.Error(context.getString(R.string.nfc_no_readable_uid))
        }
        val uidHex = BambuRfidParser.formatUid(uidBytes)
        val mifare = MifareClassic.get(tag)
            ?: return NfcReadOutcome.GenericTag(
                tagUid = uidHex,
                note = context.getString(R.string.nfc_mifare_unavailable),
            )

        // Holding a phone against a spool is shaky, so a dropped connection is retried before the
        // scan is reported as failed. It is never downgraded to a UID-only result: a Bambu spool
        // has two tags with different UIDs, so only the tray UUID in the blocks identifies it.
        val keys = BambuRfidParser.deriveSectorKeys(uidBytes)
        repeat(READ_ATTEMPTS) { attempt ->
            try {
                val parsed = BambuRfidParser.parseBlocks(uidBytes, readBlocks(mifare, keys))
                return if (parsed != null) {
                    NfcReadOutcome.BambuTag(parsed)
                } else {
                    NfcReadOutcome.GenericTag(
                        tagUid = uidHex,
                        note = context.getString(R.string.nfc_not_bambu_tag),
                    )
                }
            } catch (e: TagLostException) {
                if (attempt < READ_ATTEMPTS - 1) Thread.sleep(RETRY_DELAY_MS)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                return NfcReadOutcome.GenericTag(
                    tagUid = uidHex,
                    note = context.getString(R.string.nfc_read_failed_uid_only),
                )
            } finally {
                runCatching { mifare.close() }
            }
        }
        return NfcReadOutcome.Error(context.getString(R.string.nfc_tag_lost))
    }

    private fun readBlocks(mifare: MifareClassic, keys: List<ByteArray>): Map<Int, ByteArray> {
        mifare.connect()
        val blocks = mutableMapOf<Int, ByteArray>()
        val authedSectors = mutableMapOf<Int, Boolean>()
        for (blockIndex in TARGET_BLOCKS) {
            val sector = mifare.blockToSector(blockIndex)
            if (sector !in keys.indices) continue
            val authed = authedSectors.getOrPut(sector) {
                mifare.authenticateSectorWithKeyA(sector, keys[sector])
            }
            if (!authed) continue
            try {
                blocks[blockIndex] = mifare.readBlock(blockIndex)
            } catch (e: TagLostException) {
                throw e
            } catch (e: IOException) {
                // An unreadable block is left out; a lost tag is not, so it can be retried.
            }
        }
        return blocks
    }
}
