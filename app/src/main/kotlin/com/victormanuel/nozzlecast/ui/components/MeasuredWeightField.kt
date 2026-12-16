package com.victormanuel.nozzlecast.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.victormanuel.nozzlecast.NozzleCastApplication
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.MeasuredWeight
import com.victormanuel.nozzlecast.core.model.WeightUnit
import com.victormanuel.nozzlecast.storage.WeightUnitPreferences
import com.victormanuel.nozzlecast.ui.theme.NCColor

/** Empty spool weight Bambuddy assumes when a spool is created without one. */
const val DEFAULT_CORE_WEIGHT_GRAMS = 250

@Composable
private fun weightUnitPreferences(): WeightUnitPreferences =
    (LocalContext.current.applicationContext as NozzleCastApplication).weightUnitPreferences

/** The unit weight fields are currently typed in (g unless the user switched to oz). */
@Composable
fun currentWeightUnit(): WeightUnit {
    val unit by weightUnitPreferences().unit.collectAsStateWithLifecycle()
    return unit
}

@Composable
private fun unitLabel(unit: WeightUnit): String =
    stringResource(if (unit == WeightUnit.OUNCES) R.string.weight_unit_oz else R.string.weight_unit_g)

/**
 * A weight input whose unit sits inside the field: tapping it switches every weight field between
 * g and oz and converts what is already typed. [text] is in [currentWeightUnit]; read it with
 * [WeightUnit.parseToGrams]. [onUnitConverted] receives the converted text on a unit switch, for
 * callers that treat typing differently from conversion.
 */
@Composable
fun WeightTextField(
    text: String,
    onTextChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    onUnitConverted: (String) -> Unit = onTextChange,
) {
    val preferences = weightUnitPreferences()
    val unit by preferences.unit.collectAsStateWithLifecycle()
    // The unit [text] is expressed in; trails [unit] by one pass while the text is converted.
    var textUnit by remember { mutableStateOf(unit) }
    val currentText by rememberUpdatedState(text)
    val currentOnUnitConverted by rememberUpdatedState(onUnitConverted)
    LaunchedEffect(unit) {
        if (textUnit != unit) {
            currentOnUnitConverted(WeightUnit.convertText(currentText, textUnit, unit))
            textUnit = unit
        }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { typed -> onTextChange(typed.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }) },
        label = { Text(label) },
        suffix = {
            Text(
                text = unitLabel(textUnit),
                color = NCColor.AccentLight,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.weight_unit_switch_cd),
                    ) {
                        preferences.setUnit(if (unit == WeightUnit.GRAMS) WeightUnit.OUNCES else WeightUnit.GRAMS)
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        },
        isError = text.isNotBlank() && textUnit.parseToGrams(text) == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

/**
 * Bambuddy's linked pair: the filament left ("Remaining") and the scale reading that includes the
 * empty spool ("Measured Weight"). Typing in one fills the other (remaining = measured − empty
 * spool). Pass [coreWeightText] to let the user set the empty spool weight (new spools); leave it
 * null when the server already knows it. All texts are in [currentWeightUnit].
 */
@Composable
fun MeasuredWeightField(
    remainingText: String,
    onRemainingTextChange: (String) -> Unit,
    measuredText: String,
    onMeasuredTextChange: (String) -> Unit,
    coreWeightGrams: Int,
    labelWeightGrams: Int,
    modifier: Modifier = Modifier,
    coreWeightText: String? = null,
    onCoreWeightTextChange: (String) -> Unit = {},
) {
    val unit = currentWeightUnit()
    val unitLabel = unitLabel(unit)
    val remainingGrams = unit.parseToGrams(remainingText)
    // True once the user typed Measured Weight last (a scale reading), false after Remaining.
    var measuredIsAnchor by remember { mutableStateOf(false) }

    fun withUnit(grams: Double) = "${unit.format(grams)} $unitLabel"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (coreWeightText != null) {
            WeightTextField(
                text = coreWeightText,
                onTextChange = { typed ->
                    onCoreWeightTextChange(typed)
                    // A different empty spool weight changes either the scale reading or the filament
                    // left. Whichever the user typed last is the fact they know, so it is held fixed.
                    // Only on typing: a g/oz switch converts every field, so recomputing there would
                    // parse a stale text in the new unit and overwrite a clamped reading.
                    val newCore = unit.parseToGrams(typed)?.let { Math.round(it).toInt() }
                    val measured = unit.parseToGrams(measuredText)
                    val remaining = unit.parseToGrams(remainingText)
                    if (newCore != null) {
                        if (measuredIsAnchor && measured != null) {
                            onRemainingTextChange(
                                unit.formatInput(MeasuredWeight.remainingGrams(measured, newCore, labelWeightGrams)),
                            )
                        } else if (remaining != null) {
                            onMeasuredTextChange(unit.formatInput(remaining + newCore))
                        }
                    }
                },
                label = stringResource(R.string.edit_spool_core_weight_label),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WeightTextField(
                text = remainingText,
                onTextChange = { typed ->
                    measuredIsAnchor = false
                    onRemainingTextChange(typed)
                    onMeasuredTextChange(
                        unit.parseToGrams(typed)?.let { unit.formatInput(it + coreWeightGrams) }.orEmpty(),
                    )
                },
                onUnitConverted = onRemainingTextChange,
                label = stringResource(R.string.edit_spool_remaining_weight_label),
                modifier = Modifier.weight(1f),
            )
            WeightTextField(
                text = measuredText,
                onTextChange = { typed ->
                    measuredIsAnchor = true
                    onMeasuredTextChange(typed)
                    onRemainingTextChange(
                        unit.parseToGrams(typed)
                            ?.let { unit.formatInput(MeasuredWeight.remainingGrams(it, coreWeightGrams, labelWeightGrams)) }
                            .orEmpty(),
                    )
                },
                onUnitConverted = onMeasuredTextChange,
                label = stringResource(R.string.edit_spool_measured_weight_label),
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = if (remainingGrams != null) {
                stringResource(
                    R.string.edit_spool_measured_weight_result,
                    withUnit(coreWeightGrams.toDouble()),
                    withUnit(remainingGrams.coerceIn(0.0, labelWeightGrams.toDouble())),
                    withUnit(labelWeightGrams.toDouble()),
                )
            } else {
                stringResource(R.string.edit_spool_measured_weight_hint, withUnit(coreWeightGrams.toDouble()))
            },
            fontSize = 12.sp,
            color = NCColor.TextSecondary,
        )
    }
}
