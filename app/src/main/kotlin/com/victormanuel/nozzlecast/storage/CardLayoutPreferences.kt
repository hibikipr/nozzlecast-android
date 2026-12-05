package com.victormanuel.nozzlecast.storage

import android.content.Context
import com.victormanuel.nozzlecast.core.model.PrinterCardLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the user's selected Monitor printer card layout under [PrinterCardLayout.STORAGE_KEY].
 */
class CardLayoutPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _layout = MutableStateFlow(
        PrinterCardLayout.fromStorage(prefs.getString(PrinterCardLayout.STORAGE_KEY, null)),
    )
    val layout: StateFlow<PrinterCardLayout> = _layout.asStateFlow()

    fun setLayout(value: PrinterCardLayout) {
        prefs.edit().putString(PrinterCardLayout.STORAGE_KEY, value.storageValue).apply()
        _layout.value = value
    }

    companion object {
        private const val PREFS_NAME = "nozzlecast_prefs"
    }
}
