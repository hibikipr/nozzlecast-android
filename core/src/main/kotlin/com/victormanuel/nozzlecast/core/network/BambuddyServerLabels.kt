package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Server-side label printing on a network Brother QL configured in Bambuddy (Settings, Label Printer). */
@Serializable
data class BambuddyUiFlagsDto(
    @SerialName("label_printer_configured") val labelPrinterConfigured: Boolean? = null,
    @SerialName("label_printer_tape") val labelPrinterTape: String? = null,
)

@Serializable
data class BambuddyLabelRollSpec(
    val tape: String,
    @SerialName("length_mm") val lengthMm: Double,
)

@Serializable
data class BambuddyLabelPrintRequest(
    @SerialName("spool_ids") val spoolIds: List<Int>,
    val template: String,
    val roll: BambuddyLabelRollSpec,
    val monochrome: Boolean,
)

@Serializable
data class BambuddyLabelPrintJobDto(
    @SerialName("job_id") val jobId: String,
    val state: String = "",
    val printed: Int = 0,
    val total: Int = 0,
    val error: String? = null,
)

/** What the server says about its label printer. */
data class ServerLabelPrinterStatus(val configured: Boolean, val tape: String) {
    val isDieCutTape: Boolean get() = tape == "29x90" || tape == "62x29"

    /** Die-cut tapes have a fixed label length; continuous tape uses the chosen one. */
    fun effectiveLengthMm(chosenMm: Double): Double = when (tape) {
        "29x90" -> 90.0
        "62x29" -> 29.0
        else -> chosenMm
    }

    companion object {
        val LENGTH_OPTIONS_MM = listOf(30.0, 40.0, 50.0, 62.0, 80.0)
        val NONE = ServerLabelPrinterStatus(configured = false, tape = "50")
    }
}
