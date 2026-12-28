package com.ciallo.hyperbackground.background.config

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class BackgroundModeInheritanceTest {
    private fun prefs(values: Map<String, Any>): SharedPreferences = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(SharedPreferences::class.java),
    ) { _, method, args ->
        when (method.name) {
            "contains" -> args!![0] in values
            "getInt" -> values[args!![0]] ?: args[1]
            else -> error("Unexpected preference access: ${method.name}")
        }
    } as SharedPreferences

    private val contacts = BackgroundContract.PACKAGE_CONTACTS
    private val settings = BackgroundContract.PACKAGE_SETTINGS

    @Test fun newApplicationsAndContactsInheritGlobal() {
        val p = prefs(mapOf(BackgroundContract.SETTINGS_THEME_MODE to 2, BackgroundContract.FONT_MODE to 1))
        for (pkg in listOf(contacts, settings, "com.example.app")) {
            assertNull(BackgroundModes.readThemeOverride(p, pkg))
            assertNull(BackgroundModes.readFontOverride(p, pkg))
            assertEquals(2, BackgroundModes.readTheme(p, pkg))
            assertEquals(1, BackgroundModes.readFont(p, pkg))
        }
    }

    @Test fun explicitSystemAndLegacyContactThemeRemainIndependent() {
        val p = prefs(mapOf(
            BackgroundContract.SETTINGS_THEME_MODE to 2,
            BackgroundContract.CONTACTS_THEME_MODE to 1,
            BackgroundModes.themeKey(settings) to 0,
        ))
        assertEquals(1, BackgroundModes.readThemeOverride(p, contacts))
        assertEquals(1, BackgroundModes.readTheme(p, contacts))
        assertEquals(0, BackgroundModes.readThemeOverride(p, settings))
        assertEquals(0, BackgroundModes.readTheme(p, settings))
        assertEquals(1, BackgroundModes.readTheme(p, contacts, unified = true))
    }

    @Test fun selectingInheritanceSupersedesLegacyValueAndTracksLaterChanges() {
        val values = mutableMapOf<String, Any>(
            BackgroundContract.CONTACTS_THEME_MODE to 0,
            BackgroundContract.SETTINGS_THEME_MODE to 1,
            BackgroundContract.FONT_MODE to 2,
            BackgroundModes.themeKey(contacts) to BackgroundModes.INHERIT,
            BackgroundModes.fontKey(contacts) to BackgroundModes.INHERIT,
        )
        val p = prefs(values)
        assertNull(BackgroundModes.readThemeOverride(p, contacts))
        assertNull(BackgroundModes.readFontOverride(p, contacts))
        assertEquals(1, BackgroundModes.readTheme(p, contacts))
        assertEquals(2, BackgroundModes.readFont(p, contacts))
        values[BackgroundContract.SETTINGS_THEME_MODE] = 2
        values[BackgroundContract.FONT_MODE] = 0
        assertEquals(2, BackgroundModes.readTheme(p, contacts))
        assertEquals(0, BackgroundModes.readFont(p, contacts))
        assertEquals(0, values[BackgroundContract.CONTACTS_THEME_MODE])
    }

    @Test fun explicitColorsIndependentOfUnifiedBackgroundAndInvalidValuesInherit() {
        val p = prefs(mapOf(
            BackgroundContract.FONT_MODE to 2,
            BackgroundModes.fontKey(settings) to 0,
            BackgroundContract.SETTINGS_THEME_MODE to 1,
            BackgroundModes.themeKey(settings) to 99,
        ))
        assertEquals(0, BackgroundModes.readFontOverride(p, settings))
        assertEquals(0, BackgroundModes.readFont(p, settings))
        assertEquals(0, BackgroundModes.readFont(p, settings, unified = true))
        assertNull(BackgroundModes.readThemeOverride(p, settings))
        assertEquals(1, BackgroundModes.readTheme(p, settings))
    }
}

