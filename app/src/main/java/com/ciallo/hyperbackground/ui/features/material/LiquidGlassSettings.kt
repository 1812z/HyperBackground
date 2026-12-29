package com.ciallo.hyperbackground.ui.features.material

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.LiquidGlassParams
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.CardColorPreference
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.components.SliderPreference
import kotlin.math.roundToInt

/** Touch deformation and the static optical surface are independently adjustable. */
@Composable
internal fun LiquidGlassSettings(activity: MainActivity, dark: Boolean) {
    val params = if (dark) activity.appearance.darkLiquidGlass else activity.appearance.lightLiquidGlass
    val defaults = remember { LiquidGlassParams() }
    fun save(transform: (LiquidGlassParams) -> LiquidGlassParams) {
        activity.updateAppearance {
            if (dark) it.copy(darkLiquidGlass = transform(it.darkLiquidGlass).normalized())
            else it.copy(lightLiquidGlass = transform(it.lightLiquidGlass).normalized())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppCard(Modifier.fillMaxWidth()) {
            PreferenceSwitch(
                title = stringResource(R.string.liquid_touch_wave),
                summary = null,
                icon = null,
                checked = params.touchWave,
                onCheckedChange = { value -> save { it.copy(touchWave = value) } },
            )
            PreferenceVisibility(params.touchWave) {
                LiquidIntSlider(
                    title = stringResource(R.string.liquid_touch_strength),
                    value = params.touchStrength,
                    default = defaults.touchStrength,
                    range = 0..200,
                    suffix = "%",
                    onSave = { value -> save { it.copy(touchStrength = value) } },
                )
                LiquidIntSlider(
                    title = stringResource(R.string.liquid_touch_range),
                    value = params.touchRangeDp,
                    default = defaults.touchRangeDp,
                    range = 32..144,
                    suffix = "dp",
                    onSave = { value -> save { it.copy(touchRangeDp = value) } },
                )
            }
        }
        AppCard(Modifier.fillMaxWidth()) {
            CardColorPreference(
                title = stringResource(R.string.liquid_base_color),
                color = params.baseColorArgb,
                onReset = if (params.baseColorArgb != defaults.baseColorArgb) {
                    { save { it.copy(baseColorArgb = defaults.baseColorArgb) } }
                } else null,
                onSave = { argb -> save { it.copy(baseColorArgb = argb) } },
            )
            LiquidIntSlider(
                title = stringResource(R.string.settings_card_glass_blur_radius),
                value = params.blurRadiusDp,
                default = defaults.blurRadiusDp,
                range = 0..LiquidGlassParams.MAX_BLUR_DP,
                suffix = "dp",
                onSave = { value -> save { it.copy(blurRadiusDp = value) } },
            )
            LiquidIntSlider(
                title = stringResource(R.string.liquid_refraction_strength),
                value = params.refractionStrength,
                default = defaults.refractionStrength,
                range = 0..100,
                suffix = "%",
                onSave = { value -> save { it.copy(refractionStrength = value) } },
            )
            LiquidIntSlider(
                title = stringResource(R.string.liquid_dispersion_strength),
                value = params.dispersionStrength,
                default = defaults.dispersionStrength,
                range = 0..LiquidGlassParams.MAX_DISPERSION_STRENGTH,
                suffix = "%",
                onSave = { value -> save { it.copy(dispersionStrength = value) } },
            )
            LiquidIntSlider(
                title = stringResource(R.string.liquid_edge_width),
                value = params.edgeWidthDp,
                default = defaults.edgeWidthDp,
                range = 1..40,
                suffix = "dp",
                onSave = { value -> save { it.copy(edgeWidthDp = value) } },
            )
            LiquidIntSlider(
                title = stringResource(R.string.liquid_edge_concentration),
                value = params.edgeConcentration,
                default = defaults.edgeConcentration,
                range = 0..100,
                suffix = "%",
                onSave = { value -> save { it.copy(edgeConcentration = value) } },
            )
        }
        AppCard(Modifier.fillMaxWidth()) {
            PreferenceSwitch(
                title = stringResource(R.string.soft_glass_edge_highlight),
                summary = null,
                icon = null,
                checked = params.edgeHighlight,
                onCheckedChange = { value -> save { it.copy(edgeHighlight = value) } },
            )
            PreferenceVisibility(params.edgeHighlight) {
                LiquidIntSlider(
                    title = stringResource(R.string.liquid_highlight_strength),
                    value = params.highlightStrength,
                    default = defaults.highlightStrength,
                    range = 0..200,
                    suffix = "%",
                    onSave = { value -> save { it.copy(highlightStrength = value) } },
                )
                LiquidIntSlider(
                    title = stringResource(R.string.liquid_highlight_width),
                    value = params.highlightWidth,
                    default = defaults.highlightWidth,
                    range = 20..400,
                    suffix = "%",
                    onSave = { value -> save { it.copy(highlightWidth = value) } },
                )
            }
        }
    }
}

@Composable
private fun LiquidIntSlider(
    title: String,
    value: Int,
    default: Int,
    range: IntRange,
    suffix: String,
    onSave: (Int) -> Unit,
) {
    var draft by remember(value) { mutableFloatStateOf(value.coerceIn(range).toFloat()) }
    SliderPreference(
        label = title,
        value = draft,
        range = range.first.toFloat()..range.last.toFloat(),
        suffix = suffix,
        defaultValue = default.toFloat(),
        onValueChange = { draft = it },
        onValueChangeFinished = { onSave(it.roundToInt().coerceIn(range)) },
    )
}
