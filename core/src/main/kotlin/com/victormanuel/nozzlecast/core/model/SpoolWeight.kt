package com.victormanuel.nozzlecast.core.model

import kotlin.math.roundToInt

/** Unit a scale reading is typed in. Everything stored or sent to Bambuddy stays in grams. */
enum class WeightUnit(val storageValue: String) {
    GRAMS("g"),
    OUNCES("oz"),
    ;

    fun toGrams(value: Double): Double = if (this == OUNCES) value * GRAMS_PER_OUNCE else value

    fun fromGrams(grams: Double): Double = if (this == OUNCES) grams / GRAMS_PER_OUNCE else grams

    /** Reads typed text ("812", "28.6", "28,6") as grams; null when it isn't a non-negative number. */
    fun parseToGrams(text: String): Double? {
        val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite() || value < 0.0) return null
        return toGrams(value)
    }

    /** Whole grams, or ounces to one decimal, without the unit suffix. */
    fun format(grams: Double): String = when (this) {
        GRAMS -> grams.roundToInt().toString()
        OUNCES -> ((fromGrams(grams) * 10).roundToInt() / 10.0).toString()
    }

    /**
     * Text for an editable field: whole grams, or ounces to two decimals (0.01 oz is under 0.3 g,
     * so whole-gram values survive a g -> oz -> g round trip).
     */
    fun formatInput(grams: Double): String = when (this) {
        GRAMS -> grams.roundToInt().toString()
        OUNCES -> ((fromGrams(grams) * 100).roundToInt() / 100.0).toString().removeSuffix(".0")
    }

    companion object {
        /** Re-expresses typed text in another unit; text that isn't a weight is left alone. */
        fun convertText(text: String, from: WeightUnit, to: WeightUnit): String {
            if (from == to) return text
            val grams = from.parseToGrams(text) ?: return text
            return to.formatInput(grams)
        }

        const val STORAGE_KEY = "weight_unit"
        const val GRAMS_PER_OUNCE = 28.349523125

        fun fromStorage(raw: String?): WeightUnit = entries.firstOrNull { it.storageValue == raw } ?: GRAMS
    }
}

/**
 * Bambuddy's weigh-in arithmetic: a scale reading includes the empty spool, so the filament left
 * is the reading minus the empty spool weight (`core_weight`), and what Bambuddy stores is how
 * much of the label weight is gone (`weight_used`).
 */
object MeasuredWeight {
    /** Filament left, clamped to `0..labelWeightGrams`. */
    fun remainingGrams(measuredGrams: Double, coreWeightGrams: Int, labelWeightGrams: Int): Double =
        (measuredGrams - coreWeightGrams).coerceIn(0.0, labelWeightGrams.coerceAtLeast(0).toDouble())

    /** Filament left given Bambuddy's `weight_used`, clamped to `0..labelWeightGrams`. */
    fun remainingFromUsed(usedGrams: Double, labelWeightGrams: Int): Double {
        val label = labelWeightGrams.coerceAtLeast(0).toDouble()
        return (label - usedGrams).coerceIn(0.0, label)
    }

    /** `weight_used` for a remaining amount, to one decimal like Bambuddy. */
    fun usedFromRemaining(remainingGrams: Double, labelWeightGrams: Int): Double {
        val label = labelWeightGrams.coerceAtLeast(0).toDouble()
        return ((label - remainingGrams.coerceIn(0.0, label)) * 10).roundToInt() / 10.0
    }

    /** `weight_used` for the reading, to one decimal like Bambuddy. */
    fun usedGrams(measuredGrams: Double, coreWeightGrams: Int, labelWeightGrams: Int): Double {
        val used = labelWeightGrams.coerceAtLeast(0) - remainingGrams(measuredGrams, coreWeightGrams, labelWeightGrams)
        return (used * 10).roundToInt() / 10.0
    }
}
