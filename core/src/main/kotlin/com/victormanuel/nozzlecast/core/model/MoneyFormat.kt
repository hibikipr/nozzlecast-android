package com.victormanuel.nozzlecast.core.model

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Formats Bambuddy's cost figures with the server's currency. */
object MoneyFormat {
    /**
     * "$16.93" for USD, the bare number with two decimals when the server sent no code or an unknown one.
     */
    fun format(amount: Double, currencyCode: String?, locale: Locale = Locale.getDefault()): String {
        val currency = currencyCode?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { Currency.getInstance(it.uppercase()) }.getOrNull() }
        val formatter = if (currency != null) NumberFormat.getCurrencyInstance(locale).apply { this.currency = currency }
        else NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }
        return formatter.format(amount)
    }
}
