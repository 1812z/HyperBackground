package com.ciallo.hyperbackground.background.config

import android.content.SharedPreferences

/** Nullable override is distinct from explicit Follow system (0). An INHERIT
 * marker takes precedence over a historically stored contacts theme setting.
 */
object BackgroundModes {
    private const val FONT_PREFIX = "background_app_font:"
    private const val THEME_PREFIX = "background_app_theme:"
    const val INHERIT = -1
    fun themeKey(packageName: String) = THEME_PREFIX + packageName
    fun fontKey(packageName: String) = FONT_PREFIX + packageName

    fun affectsFont(key: String?): Boolean =
        key == null || key == BackgroundContract.FONT_MODE || key == BackgroundContract.UNIFIED || key.startsWith(FONT_PREFIX)

    fun readGlobalTheme(prefs: SharedPreferences): Int =
        explicit(prefs, BackgroundContract.SETTINGS_THEME_MODE) ?: BackgroundContract.SETTINGS_THEME_FOLLOW

    fun readGlobalFont(prefs: SharedPreferences): Int =
        explicit(prefs, BackgroundContract.FONT_MODE) ?: BackgroundContract.FONT_FOLLOW

    fun readThemeOverride(prefs: SharedPreferences, packageName: String): Int? {
        val key = themeKey(packageName)
        if (prefs.contains(key)) return explicit(prefs, key)
        // Preserve old explicit contacts settings, but fresh installs inherit globally.
        return if (packageName == BackgroundContract.PACKAGE_CONTACTS)
            explicit(prefs, BackgroundContract.CONTACTS_THEME_MODE)
        else null
    }

    fun readFontOverride(prefs: SharedPreferences, packageName: String): Int? =
        explicit(prefs, fontKey(packageName))

    // Background source selection and color preference inheritance are independent.
    @Suppress("UNUSED_PARAMETER")
    fun readTheme(prefs: SharedPreferences, packageName: String, unified: Boolean = false): Int =
        readThemeOverride(prefs, packageName) ?: readGlobalTheme(prefs)

    @Suppress("UNUSED_PARAMETER")
    fun readFont(prefs: SharedPreferences, packageName: String, unified: Boolean = false): Int =
        readFontOverride(prefs, packageName) ?: readGlobalFont(prefs)

    private fun explicit(prefs: SharedPreferences, key: String): Int? =
        runCatching { prefs.getInt(key, INHERIT) }.getOrNull()?.takeIf { it in 0..2 }
}

