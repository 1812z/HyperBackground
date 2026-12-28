package com.ciallo.hyperbackground.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round



@Composable
internal fun PreferenceSlider(
    title: String,
    summary: String? = null,
    icon: ImageVector?,
    value: Float,
    valueText: String,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    showKeyPoints: Boolean = false,
    keyPoints: List<Float>? = null,
    resetVisible: Boolean = false,
    onReset: (() -> Unit)? = null,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
) {
    var showInputDialog by remember(enabled) { mutableStateOf(false) }
    val commit = remember(value) { SliderCommitValue(value) }

    SliderPreference(
        title = title,
        enabled = enabled,
        summary = summary,
        value = value,
        valueText = valueText.takeIf { onReset == null },
        valueRange = valueRange,
        steps = steps,
        showKeyPoints = showKeyPoints,
        keyPoints = keyPoints,
        endActions = onReset?.let {
            {
                SliderResetAction(
                    valueText = valueText,
                    visible = resetVisible,
                    enabled = enabled,
                    onClick = it,
                )
            }
        },
        startAction = icon?.let { image -> { SettingsIcon(image) } },
        insideMargin = SettingsItemMargin,
        onClick = { showInputDialog = true },
        onValueChange = { commit.change(it, onValueChange) },
        onValueChangeFinished = { commit.finish(onValueChangeFinished) },
    )

    SliderValueInputDialog(
        show = enabled && showInputDialog,
        title = title,
        value = value,
        valueRange = valueRange,
        steps = steps,
        onDismiss = { showInputDialog = false },
        onSave = { newValue ->
            commit.change(newValue, onValueChange)
            commit.finish(onValueChangeFinished)
            showInputDialog = false
        },
    )
}

@Composable
internal fun SliderValueInputDialog(
    show: Boolean,
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onDismiss: () -> Unit,
    onSave: (Float) -> Unit,
    useWindowDialog: Boolean = false,
) {
    val decimalPlaces = remember(valueRange, steps) { sliderDecimalPlaces(valueRange, steps) }
    var input by remember(show, value, decimalPlaces) {
        mutableStateOf(formatSliderValue(value, decimalPlaces))
    }
    val parsedValue = input.trim().replace(',', '.').toFloatOrNull()
    val validValue = parsedValue?.takeIf { it.isFinite() && it in valueRange }
    val rangeText = stringResource(
        R.string.slider_input_range,
        formatSliderValue(valueRange.start, decimalPlaces),
        formatSliderValue(valueRange.endInclusive, decimalPlaces),
    )

    fun saveIfValid() {
        validValue?.let { onSave(snapSliderValue(it, valueRange, steps)) }
    }

    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppTextField(
                value = input,
                onValueChange = { candidate ->
                    if (candidate.isValidDecimalInput()) input = candidate
                },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.slider_input_value),
                useLabelAsPlaceholder = true,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { saveIfValid() }),
            )
            Text(
                text = rangeText,
                color = if (input.isNotBlank() && validValue == null) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                fontSize = MiuixTheme.textStyles.body2.fontSize,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                AppActionButton(
                    onClick = ::saveIfValid,
                    enabled = validValue != null,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }
    if (useWindowDialog) {
        WindowDialog(show = show, title = title, onDismissRequest = onDismiss) { content() }
    } else {
        AppDialog(show = show, title = title, onDismissRequest = onDismiss, content = content)
    }
}

private fun String.isValidDecimalInput(): Boolean {
    if (isEmpty()) return true
    var separatorSeen = false
    forEachIndexed { index, character ->
        when {
            character.isDigit() -> Unit
            character == '-' && index == 0 -> Unit
            (character == '.' || character == ',') && !separatorSeen -> separatorSeen = true
            else -> return false
        }
    }
    return true
}

private fun snapSliderValue(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
): Float {
    val coerced = value.coerceIn(valueRange)
    if (steps <= 0) return coerced
    val interval = (valueRange.endInclusive - valueRange.start) / (steps + 1)
    if (!interval.isFinite() || interval <= 0f) return coerced
    return (valueRange.start + round((coerced - valueRange.start) / interval) * interval)
        .coerceIn(valueRange)
}

private fun sliderDecimalPlaces(
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
): Int {
    if (steps <= 0) return 2
    val interval = (valueRange.endInclusive - valueRange.start) / (steps + 1)
    for (decimals in 0..4) {
        val scale = 10.0.pow(decimals)
        if (abs(interval * scale - round(interval * scale)) < 0.0001) return decimals
    }
    return 4
}

private fun formatSliderValue(value: Float, decimalPlaces: Int): String =
    String.format(Locale.ROOT, "%.${decimalPlaces}f", value)

@Composable
internal fun SliderResetAction(
    valueText: String? = null,
    visible: Boolean,
    alignToSliderEnd: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.offset(x = if (alignToSliderEnd) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (valueText != null) {
            Text(
                text = valueText,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (visible) {
                IconButton(
                    onClick = onClick,
                    enabled = enabled,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Refresh.imageVector,
                        contentDescription = stringResource(R.string.restore_default),
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}
