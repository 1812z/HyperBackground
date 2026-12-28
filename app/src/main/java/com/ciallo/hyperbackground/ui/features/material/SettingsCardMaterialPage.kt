package com.ciallo.hyperbackground.ui.features.material

import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text
import com.ciallo.hyperbackground.ui.components.materialTypeLabel
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SYSTEM
import com.ciallo.hyperbackground.ui.features.featureIcon
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.HyperLightCompatibility
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.CardColorPreference
import com.ciallo.hyperbackground.ui.components.CardBlurPreference
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.MaterialTypePreference
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.PreferenceSlider
import java.util.Locale
import kotlin.math.roundToInt
import com.ciallo.hyperbackground.ui.components.AppCard
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch

/** Observe package changes only while the material editor is present. */
@Composable
internal fun rememberMaterialHyperLightCompatibility(): HyperLightCompatibility {
    val context = LocalContext.current
    var compatibility by remember(context) { mutableStateOf(HyperLightCompatibility.check(context)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                compatibility = HyperLightCompatibility.check(context)
            }
        }
        context.registerReceiver(receiver, HyperLightCompatibility.packageChanges(), Context.RECEIVER_NOT_EXPORTED)
        compatibility = HyperLightCompatibility.check(context)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return compatibility
}

@Composable
internal fun MaterialThemeTab(
    activity: MainActivity,
    dark: Boolean,
    modifier: Modifier,
    padding: PaddingValues,
    compatibility: HyperLightCompatibility,
) {
    val appearance = activity.appearance
    val type = appearance.cardMaterialType(dark)
    val custom = type != CARD_BACKGROUND_SYSTEM
    val follows = dark && appearance.cardDarkFollowsLight
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 28.dp,
            start = 16.dp,
            end = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (dark) {
            item(key = "dark-follows-light") {
                AppCard(Modifier.fillMaxWidth()) {
                    PreferenceSwitch(
                        title = stringResource(R.string.material_follow_light),
                        icon = null,
                        summary = null,
                        checked = appearance.cardDarkFollowsLight,
                        onCheckedChange = { value ->
                            activity.updateAppearance { it.copy(cardDarkFollowsLight = value) }
                        },
                    )
                    PreferenceVisibility(follows) {
                        Text(
                            text = stringResource(
                                R.string.material_current_type,
                                stringResource(materialTypeLabel(appearance.cardMaterialType(false))),
                            ),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
        item(key = "material-type") {
            PreferenceVisibility(!follows) {
                AppCard(Modifier.fillMaxWidth()) { MaterialTypePreference(activity, dark) }
            }
        }
        item {
            // Only suppress controls, never overwrite the saved dark values. Turning the
            // follow switch off restores that page's own configuration.
            PreferenceVisibility(custom && !follows && type == CARD_BACKGROUND_SOFT_GLASS) {
                SoftGlassSection(activity, dark, compatibility)
            }
            PreferenceVisibility(custom && !follows && type == CARD_BACKGROUND_LIQUID) {
                LiquidGlassSettings(activity, dark)
            }
            PreferenceVisibility(custom && !follows && type == CARD_BACKGROUND_FROST) {
                FrostOrColorSection(activity, dark, frosted = true)
            }
            PreferenceVisibility(custom && !follows && type == CARD_BACKGROUND_COLOR) {
                FrostOrColorSection(activity, dark, frosted = false)
            }
        }
    }
}

@Composable
private fun FrostOrColorSection(activity: MainActivity, dark: Boolean, frosted: Boolean) {
    val settings = activity.appearance
    val color = when {
        frosted && dark -> settings.darkFrostColor
        frosted -> settings.lightFrostColor
        dark -> settings.darkCardColor
        else -> settings.lightCardColor
    }
    AppCard(Modifier.fillMaxWidth()) {
        CardColorPreference(
            title = stringResource(if (frosted) R.string.material_frost_color else R.string.material_solid_color),
            color = color,
            onSave = { value ->
                activity.updateAppearance {
                    when {
                        frosted && dark -> it.copy(darkFrostColor = value)
                        frosted -> it.copy(lightFrostColor = value)
                        dark -> it.copy(darkCardColor = value)
                        else -> it.copy(lightCardColor = value)
                    }
                }
            },
        )
        if (frosted) {
            CardBlurPreference(
                label = stringResource(R.string.soft_glass_blur_section),
                radius = if (dark) settings.darkCardBlur else settings.lightCardBlur,
                onSave = { value ->
                    activity.updateAppearance {
                        if (dark) it.copy(darkCardBlur = value) else it.copy(lightCardBlur = value)
                    }
                },
            )
        }
    }
}

/** 柔光专属交互、材质开关和模糊/光影/折射/背景参数分组。 */
@Composable
private fun SoftGlassSection(activity: MainActivity, dark: Boolean, compatibility: HyperLightCompatibility) {
    val params = if (dark) activity.appearance.darkSoftGlass else activity.appearance.lightSoftGlass
    val save: ((SoftGlassParams) -> SoftGlassParams) -> Unit = { transform ->
        activity.updateAppearance {
            if (dark) it.copy(darkSoftGlass = transform(it.darkSoftGlass))
            else it.copy(lightSoftGlass = transform(it.lightSoftGlass))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // This interaction is a module-only effect: HyperLight cannot override it.
        AppCard(Modifier.fillMaxWidth()) {
            PreferenceSwitch(
                title = stringResource(R.string.soft_glass_touch_glow),
                summary = null,
                icon = null,
                checked = params.touchGlow,
                onCheckedChange = { value -> save { it.copy(touchGlow = value) } },
            )
            PreferenceVisibility(params.touchGlow) {
                GlowPercentSlider(
                    label = stringResource(R.string.material_glow_size),
                    value = params.touchGlowSize,
                    defaultValue = GLASS_DEFAULTS.touchGlowSize,
                    range = 50..300,
                    onSave = { value -> save { it.copy(touchGlowSize = value) } },
                )
                GlowPercentSlider(
                    label = stringResource(R.string.material_glow_intensity),
                    value = params.touchGlowIntensity,
                    defaultValue = GLASS_DEFAULTS.touchGlowIntensity,
                    range = 0..200,
                    onSave = { value -> save { it.copy(touchGlowIntensity = value) } },
                )
            }
        }
        AppCard(Modifier.fillMaxWidth()) {
            val canSync = compatibility == HyperLightCompatibility.Supported
            val summary = when (compatibility) {
                HyperLightCompatibility.Missing -> R.string.material_sync_hyperlight_missing
                HyperLightCompatibility.Unsupported -> R.string.material_sync_hyperlight_version
                HyperLightCompatibility.Supported -> R.string.material_sync_hyperlight_summary
            }
            PreferenceSwitch(
                title = stringResource(R.string.material_sync_hyperlight),
                summary = stringResource(summary),
                icon = null,
                checked = canSync && params.syncHyperLight,
                enabled = canSync,
                onCheckedChange = { value -> save { it.copy(syncHyperLight = value) } },
            )
            // These remain available as local fallbacks if HyperLight isn't available.
            PreferenceSwitch(
                title = stringResource(R.string.soft_glass_edge_highlight),
                summary = null,
                icon = null,
                checked = params.highlight,
                onCheckedChange = { value -> save { it.copy(highlight = value) } },
            )
            val legacyTint = if (dark) activity.appearance.darkFrostColor else activity.appearance.lightFrostColor
            CardColorPreference(
                title = stringResource(R.string.soft_glass_blend_color),
                color = params.blendColorArgb ?: legacyTint,
                onReset = if (params.blendColorArgb != null) { { save { it.copy(blendColorArgb = null) } } } else null,
                onSave = { argb -> save { it.copy(blendColorArgb = argb) } },
            )
        }
        Column {
            SectionTitle(stringResource(R.string.soft_glass_blur_section))
            AppCard(Modifier.fillMaxWidth()) {
                var blur by remember(params.blurRadiusDp) { mutableFloatStateOf(params.blurRadiusDp.toFloat()) }
                // Card blur is measured in dp, unlike HyperIsland's window blur.
                PreferenceSlider(
                    title = stringResource(R.string.settings_card_glass_blur_radius),
                    icon = null,
                    value = blur,
                    valueText = blur.roundToInt().toString(),
                    valueRange = 0f..80f,
                    steps = 79,
                    resetVisible = params.blurRadiusDp != GLASS_DEFAULTS.blurRadiusDp,
                    onReset = {
                        blur = GLASS_DEFAULTS.blurRadiusDp.toFloat()
                        save { it.copy(blurRadiusDp = GLASS_DEFAULTS.blurRadiusDp) }
                    },
                    onValueChange = { blur = it.roundToInt().toFloat() },
                    onValueChangeFinished = { value -> save { it.copy(blurRadiusDp = value.roundToInt()) } },
                )
            }
        }
        Column {
            SectionTitle(stringResource(R.string.settings_card_glass_lighting_section))
            AppCard(Modifier.fillMaxWidth()) {
                DecimalSlider(stringResource(R.string.settings_card_glass_soft_light), params.softLight, GLASS_DEFAULTS.softLight) { value ->
                    save { it.copy(softLight = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_saturation), params.saturation, GLASS_DEFAULTS.saturation) { value ->
                    save { it.copy(saturation = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_brightness), params.brightness, GLASS_DEFAULTS.brightness) { value ->
                    save { it.copy(brightness = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_darker), params.darker, GLASS_DEFAULTS.darker) { value ->
                    save { it.copy(darker = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_transparency), params.transparency, GLASS_DEFAULTS.transparency) { value ->
                    save { it.copy(transparency = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_burn), params.burn, GLASS_DEFAULTS.burn) { value ->
                    save { it.copy(burn = value) }
                }
            }
        }
        Column {
            SectionTitle(stringResource(R.string.settings_card_glass_refraction_section))
            AppCard(Modifier.fillMaxWidth()) {
                DecimalSlider(stringResource(R.string.settings_card_glass_refraction), params.refraction, GLASS_DEFAULTS.refraction) { value ->
                    save { it.copy(refraction = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_edge_thickness), params.edgeThickness, GLASS_DEFAULTS.edgeThickness) { value ->
                    save { it.copy(edgeThickness = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_shape_edge_width), params.shapeEdgeWidth, GLASS_DEFAULTS.shapeEdgeWidth,
                    range = -50f..SoftGlassParams.SHAPE_EDGE_WIDTH_MAX.toFloat(),
                ) { value ->
                    save { it.copy(shapeEdgeWidth = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_shape_edge_power), params.shapeEdgePower, GLASS_DEFAULTS.shapeEdgePower) { value ->
                    save { it.copy(shapeEdgePower = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_refraction_brightness), params.reflectionLighten, GLASS_DEFAULTS.reflectionLighten) { value ->
                    save { it.copy(reflectionLighten = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_reflection), params.reflection, GLASS_DEFAULTS.reflection) { value ->
                    save { it.copy(reflection = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_directional_light), params.directionalLightIntensity, GLASS_DEFAULTS.directionalLightIntensity) { value ->
                    save { it.copy(directionalLightIntensity = value) }
                }
            }
        }
        Column {
            SectionTitle(stringResource(R.string.settings_card_glass_background_section))
            AppCard(Modifier.fillMaxWidth()) {
                DecimalSlider(stringResource(R.string.settings_card_glass_background_saturation), params.backgroundSaturation, GLASS_DEFAULTS.backgroundSaturation) { value ->
                    save { it.copy(backgroundSaturation = value) }
                }
                DecimalSlider(stringResource(R.string.settings_card_glass_background_brightness), params.backgroundBrightness, GLASS_DEFAULTS.backgroundBrightness) { value ->
                    save { it.copy(backgroundBrightness = value) }
                }
            }
        }
    }
}

@Composable
private fun GlowPercentSlider(
    label: String,
    value: Int,
    defaultValue: Int,
    range: IntRange,
    onSave: (Int) -> Unit,
) {
    var draft by remember(value) { mutableFloatStateOf(value.coerceIn(range).toFloat()) }
    fun snap(value: Float) = ((value / 5f).roundToInt() * 5).coerceIn(range)
    PreferenceSlider(
        title = label,
        icon = null,
        value = draft,
        valueText = "${draft.roundToInt()}%",
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first) / 5 - 1,
        resetVisible = value != defaultValue,
        onReset = {
            draft = defaultValue.toFloat()
            onSave(defaultValue)
        },
        onValueChange = { draft = snap(it).toFloat() },
        onValueChangeFinished = { onSave(snap(it)) },
    )
}

/** Use HyperIsland's 0.1 slider and precise reset/default display.
 * Edge-transition width alone has an extended positive range.
 */
private val GLASS_DEFAULTS = SoftGlassParams()

@Composable
private fun DecimalSlider(
    label: String,
    value: Double,
    defaultValue: Double,
    range: ClosedFloatingPointRange<Float> = -50f..50f,
    onSave: (Double) -> Unit,
) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    PreferenceSlider(
        title = label,
        icon = null,
        value = draft,
        valueText = decimalDisplay(draft),
        valueRange = range,
        steps = ((range.endInclusive - range.start) * 10).roundToInt() - 1,
        resetVisible = value != defaultValue,
        onReset = {
            draft = defaultValue.toFloat()
            // Imported exact defaults (like -0.57 and 0.04) must never be rounded to the drag increment.
            onSave(defaultValue)
        },
        onValueChange = { draft = (it * 10).roundToInt() / 10f },
        onValueChangeFinished = { value -> onSave((value * 10).roundToInt() / 10.0) },
    )
}

private fun decimalDisplay(value: Float): String {
    val hundredths = String.format(Locale.ROOT, "%.2f", value)
    return if (hundredths.endsWith("0")) String.format(Locale.ROOT, "%.1f", value) else hundredths
}
