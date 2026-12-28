package com.ciallo.hyperbackground.ui.pages

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import com.ciallo.hyperbackground.ui.theme.*
import com.ciallo.hyperbackground.background.config.ConfigManager
import kotlin.math.roundToInt

@Composable
internal fun GlassSettingsPage(activity: MainActivity, modifier: Modifier, padding: PaddingValues) {
    val prefs = activity.config
    val interfaceGlass = LocalUiGlassSettings.current
    val navigationBarGlass = LocalNavigationBarGlassSettings.current
    val cardGlass = LocalCardGlassSettings.current
    var topBarGlassEnabled by remember { mutableStateOf(prefs.getBoolean(PREF_TOP_BAR_GLASS_ENABLED, true)) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
        top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 顶栏只有开关，没有透明度 / 模糊半径调节。
        item {
            SectionTitle(stringResource(R.string.blur_effect_top_bar_section))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.top_bar_glass_effect),
                    summary = null,
                    icon = null,
                    checked = topBarGlassEnabled,
                ) { enabled ->
                    topBarGlassEnabled = enabled
                    prefs.edit().putBoolean(PREF_TOP_BAR_GLASS_ENABLED, enabled).apply()
                }
            }
        }
        item {
            SectionTitle(stringResource(R.string.blur_effect_interface_section))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                GlassSettingsControls(
                    prefs,
                    interfaceGlass,
                    GlassPreferences.Interface,
                    title = stringResource(R.string.ui_glass_effect),
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.blur_effect_navigation_bar_section))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                GlassSettingsControls(
                    prefs,
                    navigationBarGlass,
                    GlassPreferences.NavigationBar,
                    title = stringResource(R.string.navigation_bar_glass_effect),
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.blur_effect_cards_section))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                GlassSettingsControls(
                    prefs,
                    cardGlass,
                    GlassPreferences.Cards,
                    title = stringResource(R.string.card_glass_effect),
                    summary = stringResource(R.string.card_glass_effect_summary),
                )
            }
        }
    }
}

@Composable
private fun GlassSettingsControls(
    prefs: ConfigManager,
    glass: UiGlassSettings,
    preferences: GlassPreferences,
    title: String,
    summary: String? = null,
) {
    PreferenceSwitch(title = title, summary = summary, icon = null, checked = glass.enabled) { enabled ->
        glass.enabled = enabled
        prefs.edit().putBoolean(preferences.enabledKey, enabled).apply()
    }
    PreferenceVisibility(glass.enabled) {
        Column {
            GlassParameterSliders(prefs, glass, preferences)
        }
    }
}

@Composable
private fun GlassParameterSliders(
    prefs: ConfigManager,
    glass: UiGlassSettings,
    preferences: GlassPreferences,
) {
    PreferenceSlider(
        title = stringResource(R.string.transparency),
        icon = null,
        value = glass.transparency.toFloat(),
        valueText = "${glass.transparency}%",
        valueRange = 0f..MAX_UI_GLASS_TRANSPARENCY.toFloat(),
        steps = MAX_UI_GLASS_TRANSPARENCY.toInt() - 1,
        onValueChange = { glass.transparency = it.roundToInt().toLong() },
        onValueChangeFinished = { prefs.edit().putLong(preferences.transparencyKey, it.roundToInt().toLong()).apply() },
    )
    PreferenceSlider(
        title = stringResource(R.string.ui_glass_blur_radius),
        icon = null,
        value = glass.blurRadius.toFloat(),
        valueText = "${glass.blurRadius} dp",
        valueRange = 0f..MAX_UI_GLASS_BLUR_RADIUS.toFloat(),
        steps = MAX_UI_GLASS_BLUR_RADIUS.toInt() - 1,
        onValueChange = { glass.blurRadius = it.roundToInt().toLong() },
        onValueChangeFinished = { prefs.edit().putLong(preferences.blurRadiusKey, it.roundToInt().toLong()).apply() },
    )
}
