package com.ciallo.hyperbackground.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupVisuals
import top.yukonga.miuix.kmp.material.GlassColorLayer
import top.yukonga.miuix.kmp.material.GlassMaterial

internal const val PREF_GLASS_EFFECTS_ENABLED = "pref_glass_effects_enabled"
internal const val PREF_UI_GLASS_ENABLED = "pref_ui_glass_enabled"
internal const val PREF_UI_GLASS_TRANSPARENCY = "pref_ui_glass_transparency"
internal const val PREF_UI_GLASS_BLUR_RADIUS = "pref_ui_glass_blur_radius"
internal const val PREF_CARD_GLASS_ENABLED = "pref_card_glass_enabled"
internal const val PREF_CARD_GLASS_TRANSPARENCY = "pref_card_glass_transparency"
internal const val PREF_CARD_GLASS_BLUR_RADIUS = "pref_card_glass_blur_radius"
internal const val PREF_NAVIGATION_BAR_GLASS_ENABLED = "pref_navigation_bar_glass_enabled"
internal const val PREF_NAVIGATION_BAR_GLASS_TRANSPARENCY = "pref_navigation_bar_glass_transparency"
internal const val PREF_NAVIGATION_BAR_GLASS_BLUR_RADIUS = "pref_navigation_bar_glass_blur_radius"
internal const val PREF_NAVIGATION_BAR_STYLE = "pref_navigation_bar_style"
internal const val PREF_TOP_BAR_GLASS_ENABLED = "pref_top_bar_glass_enabled"
internal const val DEFAULT_UI_GLASS_ENABLED = true
internal const val DEFAULT_UI_GLASS_TRANSPARENCY = 5L
internal const val DEFAULT_UI_GLASS_BLUR_RADIUS = 30L
internal const val MAX_UI_GLASS_TRANSPARENCY = 100L
internal const val MAX_UI_GLASS_BLUR_RADIUS = 80L

/** 顶栏（PageTopAppBar）通透模糊的独立开关，默认开启；不提供强度调节。 */
internal const val DEFAULT_TOP_BAR_GLASS_ENABLED = true

@Stable
internal class UiGlassSettings(
    enabled: Boolean = DEFAULT_UI_GLASS_ENABLED,
    transparency: Long = DEFAULT_UI_GLASS_TRANSPARENCY,
    blurRadius: Long = DEFAULT_UI_GLASS_BLUR_RADIUS,
) {
    var enabled by mutableStateOf(enabled)
    var transparency by mutableLongStateOf(transparency.coerceIn(0, MAX_UI_GLASS_TRANSPARENCY))
    var blurRadius by mutableLongStateOf(blurRadius.coerceIn(0, MAX_UI_GLASS_BLUR_RADIUS))

    val tintStrength: Float get() = 1f - transparency.toFloat() / MAX_UI_GLASS_TRANSPARENCY
    val blurRadiusDp get() = blurRadius.toInt().dp
}

internal enum class GlassPreferences(
    val enabledKey: String,
    val transparencyKey: String,
    val blurRadiusKey: String,
    val defaultEnabled: Boolean,
) {
    Interface(PREF_UI_GLASS_ENABLED, PREF_UI_GLASS_TRANSPARENCY, PREF_UI_GLASS_BLUR_RADIUS, DEFAULT_UI_GLASS_ENABLED),
    Cards(PREF_CARD_GLASS_ENABLED, PREF_CARD_GLASS_TRANSPARENCY, PREF_CARD_GLASS_BLUR_RADIUS, false),
    NavigationBar(
        PREF_NAVIGATION_BAR_GLASS_ENABLED,
        PREF_NAVIGATION_BAR_GLASS_TRANSPARENCY,
        PREF_NAVIGATION_BAR_GLASS_BLUR_RADIUS,
        true,
    ),
}

internal val LocalGlassEffectsEnabled = compositionLocalOf { true }
internal val LocalTopBarGlassEnabled = compositionLocalOf { DEFAULT_TOP_BAR_GLASS_ENABLED }
internal val LocalUiGlassSettings = staticCompositionLocalOf { UiGlassSettings() }
internal val LocalNavigationBarGlassSettings = staticCompositionLocalOf { UiGlassSettings() }
internal val LocalCardGlassSettings = staticCompositionLocalOf {
    UiGlassSettings(enabled = GlassPreferences.Cards.defaultEnabled)
}

@Composable
internal fun isGlassEnabled(settings: UiGlassSettings = LocalUiGlassSettings.current): Boolean =
    LocalGlassEffectsEnabled.current && settings.enabled

@Composable
internal fun uiGlassMaterial(
    base: GlassMaterial,
    settings: UiGlassSettings = LocalUiGlassSettings.current,
): GlassMaterial {
    val tintStrength = settings.tintStrength
    val blurRadius = settings.blurRadiusDp
    return remember(base, tintStrength, blurRadius) {
        base.copy(
            blurRadius = blurRadius,
            first = base.first.scaleAlpha(tintStrength),
            second = base.second?.scaleAlpha(tintStrength),
            third = base.third?.scaleAlpha(tintStrength),
        )
    }
}

@Composable
internal fun uiGlassPopupVisuals(
    settings: UiGlassSettings = LocalUiGlassSettings.current,
): GlassPopupVisuals = GlassPopupDefaults.visuals(
    material = uiGlassMaterial(GlassPopupDefaults.material(), settings),
    stroke = if (isGlassEnabled(settings)) GlassPopupDefaults.stroke() else null,
)

private fun GlassColorLayer.scaleAlpha(strength: Float): GlassColorLayer =
    copy(color = color.copy(alpha = color.alpha * strength))
internal data class AppWallpaper(val image: Boolean?)
internal val LocalAppWallpaper = staticCompositionLocalOf<AppWallpaper?> { null }

@Composable
internal fun GlassTheme(
    preferences: android.content.SharedPreferences,
    navigationBlurDefault: Boolean,
    content: @Composable () -> Unit,
) {
    var glassEnabled by remember { mutableStateOf(preferences.getBoolean(PREF_GLASS_EFFECTS_ENABLED, true)) }
    var topBarEnabled by remember { mutableStateOf(preferences.getBoolean(PREF_TOP_BAR_GLASS_ENABLED, true)) }
    val interfaceGlass = rememberGlass(preferences, GlassPreferences.Interface, true)
    val navigationGlass = rememberGlass(preferences, GlassPreferences.NavigationBar, navigationBlurDefault)
    val cardGlass = rememberGlass(preferences, GlassPreferences.Cards, false)
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PREF_GLASS_EFFECTS_ENABLED) glassEnabled = preferences.getBoolean(key, true)
            if (key == PREF_TOP_BAR_GLASS_ENABLED) topBarEnabled = preferences.getBoolean(key, true)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalGlassEffectsEnabled provides glassEnabled,
        LocalTopBarGlassEnabled provides topBarEnabled,
        LocalUiGlassSettings provides interfaceGlass,
        LocalNavigationBarGlassSettings provides navigationGlass,
        LocalCardGlassSettings provides cardGlass,
        content = content,
    )
}

@Composable
private fun rememberGlass(
    preferences: android.content.SharedPreferences,
    group: GlassPreferences,
    defaultEnabled: Boolean,
): UiGlassSettings = remember(preferences, group) {
    UiGlassSettings(
        enabled = preferences.getBoolean(group.enabledKey, defaultEnabled),
        transparency = preferences.getLong(group.transparencyKey, DEFAULT_UI_GLASS_TRANSPARENCY),
        blurRadius = preferences.getLong(group.blurRadiusKey, DEFAULT_UI_GLASS_BLUR_RADIUS),
    )
}
