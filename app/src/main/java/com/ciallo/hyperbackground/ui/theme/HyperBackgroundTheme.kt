package com.ciallo.hyperbackground.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowInsetsControllerCompat
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.ui.pages.UpdateAvailableDialog
import com.ciallo.hyperbackground.ui.components.AppModalHost
import com.ciallo.hyperbackground.ui.theme.GlassTheme
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.ciallo.hyperbackground.ui.MainActivity

@Composable
internal fun MainActivity.HyperBackgroundTheme(content: @Composable (ThemeOptions) -> Unit) {
    var themeMode by remember { mutableIntStateOf(config.getInt(BackgroundContract.UI_THEME_MODE, 0)) }
    var themeColorEnabled by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_THEME_COLOR_ENABLED, true))
    }
    var monet by remember { mutableStateOf(config.getBoolean(BackgroundContract.UI_MONET, true)) }
    var accent by remember { mutableIntStateOf(config.getInt(BackgroundContract.UI_ACCENT, 0xFF6980FF.toInt())) }
    val systemDark = isSystemInDarkTheme()
    val dark = themeMode == 2 || themeMode == 0 && systemDark
    val baseColorMode = when (themeMode) {
        1 -> ColorSchemeMode.Light
        2 -> ColorSchemeMode.Dark
        else -> ColorSchemeMode.System
    }
    val colorMode = if (themeColorEnabled) {
        when (themeMode) {
            1 -> ColorSchemeMode.MonetLight
            2 -> ColorSchemeMode.MonetDark
            else -> ColorSchemeMode.MonetSystem
        }
    } else {
        baseColorMode
    }
    val controller = remember(colorMode, themeColorEnabled, monet, accent, dark) {
        ThemeController(
            colorSchemeMode = colorMode,
            keyColor = if (themeColorEnabled && !monet) Color(accent) else null,
            isDark = dark,
        )
    }
    MiuixTheme(controller = controller) {
        LaunchedEffect(dark) {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
        GlassTheme(config, bottomBarBlurEnabled) {
            AppModalHost {
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                    content(ThemeOptions(themeMode, themeColorEnabled, monet, accent,
                        onThemeMode = { themeMode = it; config.edit().putInt(BackgroundContract.UI_THEME_MODE, it).apply() },
                        onColorEnabled = { themeColorEnabled = it; config.edit().putBoolean(BackgroundContract.UI_THEME_COLOR_ENABLED, it).apply() },
                        onMonet = { monet = it; config.edit().putBoolean(BackgroundContract.UI_MONET, it).apply() },
                        onAccent = { accent = it; monet = false; config.edit().putInt(BackgroundContract.UI_ACCENT, it)
                            .putBoolean(BackgroundContract.UI_MONET, false).apply() }))
                    UpdateAvailableDialog(this@HyperBackgroundTheme)
                }
            }
        }
    }
}

internal data class ThemeOptions(
    val mode: Int, val colorEnabled: Boolean, val monet: Boolean, val accent: Int,
    val onThemeMode: (Int) -> Unit, val onColorEnabled: (Boolean) -> Unit,
    val onMonet: (Boolean) -> Unit, val onAccent: (Int) -> Unit,
)
