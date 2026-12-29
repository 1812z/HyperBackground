package com.ciallo.hyperbackground.ui.pages.settings

import com.ciallo.hyperbackground.ui.components.BackgroundSourceSettings
import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.LocalWallpaperCardBackdrop
import com.ciallo.hyperbackground.ui.theme.LocalCardGlassSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.ColorPaletteDialog
import com.ciallo.hyperbackground.ui.components.AppActionTextButton as TextButton
import com.ciallo.hyperbackground.ui.components.AppDialog
import com.ciallo.hyperbackground.ui.components.BackgroundPickerPreference
import com.ciallo.hyperbackground.ui.components.PageDropdownPreference
import com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow
import com.ciallo.hyperbackground.ui.components.SliderPreference
import com.ciallo.hyperbackground.ui.components.UiCard
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown

@Composable
internal fun ModuleAppearanceCard(
    activity: MainActivity,
    themeMode: Int,
    themeColorEnabled: Boolean,
    monet: Boolean,
    accent: Int,
    onThemeMode: (Int) -> Unit,
    onThemeColorEnabled: (Boolean) -> Unit,
    onMonet: (Boolean) -> Unit,
    onAccent: (Int) -> Unit,
    onOpenGlass: () -> Unit,
) {
    val config = activity.config
    var showColorDialog by remember { mutableStateOf(false) }
    val themes = listOf(stringResource(R.string.follow_system), stringResource(R.string.light), stringResource(R.string.dark))
    UiCard(activity, Modifier.fillMaxWidth()) {
        Column {
            PreferenceDropdown(
                title = stringResource(R.string.module_theme),
                icon = MiuixIcons.Symbol.DisplayBrightness.imageVector,
                summary = null,
                items = themes,
                selectedIndex = themeMode.coerceIn(themes.indices),
                onSelectedIndexChange = onThemeMode,
            )
            PreferenceSwitch(
                title = stringResource(R.string.theme_color_enabled),
                icon = MiuixIcons.Symbol.Theme.imageVector,
                summary = stringResource(R.string.theme_color_enabled_summary),
                checked = themeColorEnabled,
                onCheckedChange = onThemeColorEnabled,
            )
            PreferenceVisibility(themeColorEnabled) {
                PreferenceSwitch(
                    title = stringResource(R.string.monet),
                    icon = MiuixIcons.Symbol.SystemPersonalization.imageVector,
                    summary = stringResource(R.string.monet_summary),
                    checked = monet,
                    onCheckedChange = onMonet,
                )
            }
            PreferenceVisibility(themeColorEnabled && !monet) {
                SettingsActionWithArrow(
                    title = stringResource(R.string.custom_color),
                    summary = stringResource(R.string.custom_color_summary),
                    icon = MiuixIcons.Symbol.Tune.imageVector,
                    onClick = {
                        showColorDialog = true
                    },
                )
            }
            ColorPaletteDialog(
                title = stringResource(R.string.choose_color),
                show = showColorDialog,
                initialColor = Color(accent),
                onDismiss = { showColorDialog = false },
                onSave = { selected ->
                    onAccent(selected.toArgb())
                    showColorDialog = false
                },
            )
            BackgroundSourceSettings(activity = activity)
            // Glass cards multiply the component opacity by the tint strength.
            val showCardOpacity = LocalWallpaperCardBackdrop.current == null ||
                LocalCardGlassSettings.current.tintStrength > 0f
            PreferenceVisibility(showCardOpacity) {
                var cardOpacity by remember(activity.cardOpacity) { mutableFloatStateOf(activity.cardOpacity * 100f) }
                SliderPreference(
                    label = stringResource(R.string.card_opacity),
                    value = cardOpacity,
                    range = 0f..100f,
                    suffix = "%",
                    defaultValue = 100f,
                    onValueChange = { cardOpacity = it },
                    onValueChangeFinished = { activity.updateCardOpacity(it / 100f) },
                )
            }
            PreferenceDropdown(
                title = stringResource(R.string.navigation_bar_style),
                icon = MiuixIcons.Symbol.Sidebar.imageVector,
                summary = null,
                items = listOf(stringResource(R.string.default_option), "HyperOS 3", "HyperOS 4",
                    stringResource(R.string.liquid_glass)),
                selectedIndex = activity.navigationStyle,
                onSelectedIndexChange = activity::updateNavigationStyle,
            )
            var glassEnabled by remember {
                mutableStateOf(activity.config.getBoolean(com.ciallo.hyperbackground.ui.theme.PREF_GLASS_EFFECTS_ENABLED, true))
            }
            PreferenceSwitch(
                title = stringResource(R.string.glass_effects_master_switch),
                icon = MiuixIcons.Symbol.Layers.imageVector,
                summary = null,
                checked = glassEnabled,
                onCheckedChange = {
                    glassEnabled = it
                    activity.config.edit().putBoolean(com.ciallo.hyperbackground.ui.theme.PREF_GLASS_EFFECTS_ENABLED, it).apply()
                },
            )
            PreferenceVisibility(glassEnabled) {
                com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow(
                    title = stringResource(R.string.blur_effect_settings),
                    icon = MiuixIcons.Symbol.Tune.imageVector,
                    onClick = onOpenGlass,
                )
            }
        }
    }
}
