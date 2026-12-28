package com.ciallo.hyperbackground.ui.features.background

import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.features.featureIcon
import com.ciallo.hyperbackground.ui.features.FeatureList
import com.ciallo.hyperbackground.ui.components.AppCard

import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.SliderPreference
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch

@Composable
internal fun GradientPage(activity: MainActivity, padding: PaddingValues, top: Boolean) {
    val config = activity.config
    var clear by remember { mutableStateOf(config.getBoolean(BackgroundContract.UI_TOP_CLEAR_ENABLED, false)) }
    var blur by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_TOP_BLUR_ENABLED, true))
    }
    var bottomGradient by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, false))
    }
    var bottomClear by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, false))
    }
    FeatureList(padding = padding) {
        item {
            if (top) TopGradientFields(
                activity = activity,
                blur = blur,
                clear = clear,
                bottomActive = bottomGradient && !bottomClear,
                onBlurChange = { value ->
                    blur = value
                    if (value) bottomGradient = false
                    config.edit().putBoolean(BackgroundContract.UI_TOP_BLUR_ENABLED, value)
                        .also { if (value) it.putBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, false) }
                        .apply()
                },
                onClearChange = { value ->
                    clear = value
                    config.edit().putBoolean(BackgroundContract.UI_TOP_CLEAR_ENABLED, value)
                        .putBoolean(BackgroundContract.UI_TOP_BLUR_ENABLED, blur)
                        .apply()
                },
            )
            else BottomGradientFields(
                activity = activity,
                gradient = bottomGradient,
                clear = bottomClear,
                onGradientChange = { value ->
                    bottomGradient = value
                    if (value) blur = false
                    config.edit().putBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, value)
                        .also { if (value) it.putBoolean(BackgroundContract.UI_TOP_BLUR_ENABLED, false) }
                        .apply()
                },
                onClearChange = { value ->
                    bottomClear = value
                    config.edit().putBoolean(BackgroundContract.UI_BOTTOM_CLEAR_ENABLED, value)
                        .putBoolean(BackgroundContract.UI_BOTTOM_GRADIENT_ENABLED, bottomGradient)
                        .apply()
                },
            )
        }
    }
}

@Composable
private fun TopGradientFields(
    activity: MainActivity,
    blur: Boolean,
    clear: Boolean,
    bottomActive: Boolean,
    onBlurChange: (Boolean) -> Unit,
    onClearChange: (Boolean) -> Unit,
) {
    val config = activity.config
    var strength by remember {
        mutableFloatStateOf(config.getInt(BackgroundContract.UI_TOP_BLUR_STRENGTH, 10).coerceIn(0, 100).toFloat())
    }
    var opacity by remember {
        mutableFloatStateOf(config.getInt(BackgroundContract.UI_TOP_BLUR_OPACITY, 100).coerceIn(0, 100).toFloat())
    }
    val motion = spring<IntSize>(dampingRatio = 0.82f, stiffness = 420f)
    val active = blur && !clear && !bottomActive
    AppCard(Modifier.fillMaxWidth()) {
        Column {
            PreferenceSwitch(
                title = stringResource(R.string.top_blur),
                icon = featureIcon(R.string.top_blur),
                summary = stringResource(R.string.top_blur_summary) + " · " +
                    stringResource(R.string.gradient_blur_conflict),
                checked = active,
                enabled = !clear,
                onCheckedChange = { onBlurChange(it) },
            )
            PreferenceVisibility(active) {
                Column {
                    SliderPreference(
                        label = stringResource(R.string.blur_strength), value = strength,
                        range = 0f..100f, suffix = "%", defaultValue = 10f,
                        onValueChange = { strength = it },
                        onValueChangeFinished = {
                            config.edit().putInt(BackgroundContract.UI_TOP_BLUR_STRENGTH, it.toInt()).apply()
                        },
                    )
                    SliderPreference(
                        label = stringResource(R.string.top_blur_opacity), value = opacity,
                        range = 0f..100f, suffix = "%", defaultValue = 100f,
                        onValueChange = { opacity = it },
                        onValueChangeFinished = {
                            config.edit().putInt(BackgroundContract.UI_TOP_BLUR_OPACITY, it.toInt()).apply()
                        },
                    )
                }
            }
            PreferenceSwitch(
                title = stringResource(R.string.top_clear),
                icon = featureIcon(R.string.top_clear),
                summary = stringResource(R.string.top_clear_summary),
                checked = clear,
                enabled = !blur || clear,
                onCheckedChange = { onClearChange(it) },
            )
        }
    }
}

@Composable
private fun BottomGradientFields(
    activity: MainActivity,
    gradient: Boolean,
    clear: Boolean,
    onGradientChange: (Boolean) -> Unit,
    onClearChange: (Boolean) -> Unit,
) {
    val config = activity.config
    var strength by remember {
        mutableFloatStateOf(config.getInt(BackgroundContract.UI_BOTTOM_GRADIENT_STRENGTH, 10).coerceIn(0, 100).toFloat())
    }
    var opacity by remember {
        mutableFloatStateOf(config.getInt(BackgroundContract.UI_BOTTOM_GRADIENT_OPACITY, 100).coerceIn(0, 100).toFloat())
    }
    AppCard(Modifier.fillMaxWidth()) {
        Column {
            PreferenceSwitch(
                title = stringResource(R.string.bottom_gradient_enabled),
                icon = featureIcon(R.string.bottom_gradient_enabled),
                summary = stringResource(R.string.bottom_gradient_enabled_summary) + " · " +
                    stringResource(R.string.gradient_blur_conflict),
                checked = gradient && !clear,
                enabled = !clear,
                onCheckedChange = { value ->
                    onGradientChange(value)
                },
            )
            PreferenceVisibility(gradient && !clear) {
                Column {
                    SliderPreference(
                        label = stringResource(R.string.bottom_gradient_strength), value = strength,
                        range = 0f..100f, suffix = "%", defaultValue = 10f,
                        onValueChange = { strength = it },
                        onValueChangeFinished = {
                            config.edit().putInt(BackgroundContract.UI_BOTTOM_GRADIENT_STRENGTH, it.toInt()).apply()
                        },
                    )
                    SliderPreference(
                        label = stringResource(R.string.bottom_gradient_opacity), value = opacity,
                        range = 0f..100f, suffix = "%", defaultValue = 100f,
                        onValueChange = { opacity = it },
                        onValueChangeFinished = {
                            config.edit().putInt(BackgroundContract.UI_BOTTOM_GRADIENT_OPACITY, it.toInt()).apply()
                        },
                    )
                }
            }
            PreferenceSwitch(
                title = stringResource(R.string.bottom_clear),
                icon = featureIcon(R.string.bottom_clear),
                summary = stringResource(R.string.bottom_clear_summary),
                checked = clear,
                enabled = !gradient || clear,
                onCheckedChange = { value ->
                    onClearChange(value)
                },
            )
        }
    }
}
