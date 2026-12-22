package com.victormanuel.nozzlecast.core.niimbot

// Print-task selection ported from niimbluelib by MultiMote (MIT License),
// https://github.com/MultiMote/niimbluelib, src/print_tasks/index.ts (findPrintTask, modelPrintTasks)
// and src/printer_models.ts (model ids), restricted to the D110 family.

/** Which reference print task drives the job. */
enum class NiimbotPrintVariant {
    /** B1PrintTask: SetDensity, SetLabelType, PrintStart(7b); per page PageStart, SetPageSize(6b), rows, PageEnd. */
    B1,

    /** D110MV4PrintTask: SetLabelType, SetDensity, PrintStart(9b); per page PrintStatus, SetPageSize(13b), rows, PageEnd. */
    D110M_V4,

    /** D110PrintTask: SetDensity, SetLabelType, PrintStart(1b); per page PrintClear, PageStart, SetPageSize(4b), PrintQuantity, rows, PageEnd. */
    D110;

    companion object {
        /** Model ids of the classic D110 (PrinterModel.D110). */
        val D110_MODEL_IDS = listOf(2304, 2305)

        /** Model id of the D110_M (PrinterModel.D110_M). */
        const val D110_M_MODEL_ID = 2320

        /** Mirrors findPrintTask for the D110 family. */
        fun select(modelId: Int?, protocolVersion: Int): NiimbotPrintVariant {
            if (modelId != null) {
                if (modelId in D110_MODEL_IDS) return D110
                if (modelId == D110_M_MODEL_ID) return if (protocolVersion == 4) D110M_V4 else B1
            }
            return if (protocolVersion >= 4) D110M_V4 else B1
        }
    }
}

/** Pure helpers for the Android BLE transport, unit-tested on the JVM. */
object NiimbotBle {
    /** GATT service the NIIMBOT data characteristic lives in. */
    const val SERVICE_UUID = "E7810A71-73AE-499D-8C15-FAA9AEF0C3F2"

    /** Advertised names start with the model name (for example "D110_M-<serial>"). */
    val MODEL_NAME_PREFIXES = listOf(
        "B11", "B16", "B18", "B2", "B203", "B21", "B3", "B31", "B32", "B3S", "B4", "B50", "BETTY",
        "C1", "D101", "D11", "D110", "D41", "D61", "DXX", "EP1C", "EP2M", "EP3M", "ET10", "FUST",
        "H1", "HI_D110", "HI_NB_D11", "JC_M90", "JCB3S", "K2", "K3", "K4", "M2", "M3", "MP3K",
        "N1", "P1", "P18", "S1", "S3", "S6", "T2S", "T6", "T7", "T8", "TP2M", "Z401",
    )

    fun looksLikeNiimbot(name: String?): Boolean {
        val upper = name?.trim()?.uppercase() ?: return false
        return upper.isNotEmpty() && MODEL_NAME_PREFIXES.any { upper.startsWith(it) }
    }

    /** Splits [bytes] into pieces of at most [maxLength] bytes, in order; below 1 is treated as 20. */
    fun chunks(bytes: ByteArray, maxLength: Int): List<ByteArray> {
        val size = if (maxLength < 1) 20 else maxLength
        return (bytes.indices step size).map { bytes.copyOfRange(it, minOf(it + size, bytes.size)) }
    }
}
