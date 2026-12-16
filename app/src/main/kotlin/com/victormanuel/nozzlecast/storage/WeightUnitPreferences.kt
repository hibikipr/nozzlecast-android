package com.victormanuel.nozzlecast.storage

import android.content.Context
import com.victormanuel.nozzlecast.core.model.WeightUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the unit scale readings are typed in under [WeightUnit.STORAGE_KEY]. Grams by default.
 */
class WeightUnitPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _unit = MutableStateFlow(WeightUnit.fromStorage(prefs.getString(WeightUnit.STORAGE_KEY, null)))
    val unit: StateFlow<WeightUnit> = _unit.asStateFlow()

    fun setUnit(value: WeightUnit) {
        prefs.edit().putString(WeightUnit.STORAGE_KEY, value.storageValue).apply()
        _unit.value = value
    }

    companion object {
        private const val PREFS_NAME = "nozzlecast_prefs"
    }
}
