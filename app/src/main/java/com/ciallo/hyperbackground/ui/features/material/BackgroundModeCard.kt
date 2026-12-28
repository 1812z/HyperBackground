package com.ciallo.hyperbackground.ui.features.material

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundModes
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.*
import com.ciallo.hyperbackground.ui.features.*

/** A null package edits the shared fallback; an app can explicitly override or dynamically inherit it. */
@Composable
internal fun BackgroundModeCard(activity: MainActivity, packageName: String?) {
    val prefs = activity.config
    val themeKey = packageName?.let(BackgroundModes::themeKey) ?: BackgroundContract.SETTINGS_THEME_MODE
    val fontKey = packageName?.let(BackgroundModes::fontKey) ?: BackgroundContract.FONT_MODE
    val scoped = packageName != null
    val globalTheme = BackgroundModes.readGlobalTheme(prefs)
    val globalFont = BackgroundModes.readGlobalFont(prefs)
    var theme by remember(packageName, activity.revision) {
        mutableIntStateOf(if (packageName == null) globalTheme
            else BackgroundModes.readThemeOverride(prefs, packageName) ?: BackgroundModes.INHERIT)
    }
    var font by remember(packageName, activity.revision) {
        mutableIntStateOf(if (packageName == null) globalFont
            else BackgroundModes.readFontOverride(prefs, packageName) ?: BackgroundModes.INHERIT)
    }
    val follow = stringResource(R.string.follow_system)
    val themeOptions = listOf(follow, stringResource(R.string.light), stringResource(R.string.dark))
    val fontOptions = listOf(follow, stringResource(R.string.light_text), stringResource(R.string.dark_text))
    val themeItems = if (scoped)
        listOf(stringResource(R.string.palette_follow_global, themeOptions[globalTheme])) + themeOptions
    else themeOptions
    val fontItems = if (scoped)
        listOf(stringResource(R.string.palette_follow_global, fontOptions[globalFont])) + fontOptions
    else fontOptions

    AppCard(Modifier.fillMaxWidth()) {
        PreferenceDropdown(
            title = stringResource(R.string.settings_theme),
            icon = featureIcon(R.string.settings_theme),
            summary = stringResource(R.string.palette_mode_restart),
            items = themeItems,
            selectedIndex = if (scoped) theme + 1 else theme,
            onSelectedIndexChange = { index ->
                theme = if (scoped) index - 1 else index
                prefs.edit().putInt(themeKey, theme).apply()
            },
        )
        PreferenceDropdown(
            title = stringResource(R.string.text_color),
            icon = featureIcon(R.string.text_color),
            summary = null,
            items = fontItems,
            selectedIndex = if (scoped) font + 1 else font,
            onSelectedIndexChange = { index ->
                font = if (scoped) index - 1 else index
                prefs.edit().putInt(fontKey, font).apply()
            },
        )
    }
}
