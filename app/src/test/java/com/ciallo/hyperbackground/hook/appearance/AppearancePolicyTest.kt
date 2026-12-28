package com.ciallo.hyperbackground.hook.appearance

import android.content.SharedPreferences
import android.content.res.Configuration
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class AppearancePolicyTest {
    private fun prefs(values: Map<String, Any>): SharedPreferences = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(SharedPreferences::class.java),
    ) { _, method, args ->
        when (method.name) {
            "contains" -> args!![0] in values
            "getInt", "getBoolean" -> values[args!![0]] ?: args[1]
            else -> error("Unexpected preference access: ${method.name}")
        }
    } as SharedPreferences

    @Test fun followAndUnknownNeverCreateLocalOverride() {
        val current = Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_YES
        assertNull(localUiMode(current, BackgroundContract.SETTINGS_THEME_FOLLOW))
        assertNull(localUiMode(current, -1))
    }

    @Test fun changingNightPreservesUiType() {
        val current = Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_YES
        assertEquals(Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_NO,
            localUiMode(current, BackgroundContract.SETTINGS_THEME_LIGHT))
        assertEquals(current, localUiMode(current, BackgroundContract.SETTINGS_THEME_DARK))
    }

    @Test fun unsetPalettePreservesOemAndEachRoleIsIndependent() {
        val entries = MiuixPaletteConfig.entries
        assertEquals(6, entries.map { it.key }.toSet().size)
        assertTrue(MiuixPaletteConfig.read(prefs(emptyMap())).isEmpty())
        val dark = entries.first { it.dark && it.role == MiuixPaletteConfig.Role.PRIMARY }
        val chosen = 0xAABBCCDD.toInt()
        assertEquals(mapOf(dark to chosen), MiuixPaletteConfig.read(prefs(mapOf(dark.key to chosen))))
    }

    @Test fun importedInvalidValuesAreNotForced() {
        val key = MiuixPaletteConfig.entries.first().key
        assertTrue(MiuixPaletteConfig.read(prefs(mapOf(key to "not an ARGB int"))).isEmpty())
        assertTrue(MiuixPaletteConfig.affects(MiuixPaletteConfig.ENABLED))
        assertTrue(MiuixPaletteConfig.affects(key))
        assertTrue(MiuixPaletteConfig.affects(null))
        assertFalse(MiuixPaletteConfig.affects("other"))
    }

    @Test fun scopedPaletteInheritsAndCanDisableGlobalWithoutDestroyingSavedColors() {
        val config = MiuixPaletteConfig
        val app = "com.android.calendar"
        val role = config.entries.first()
        val global = 0xFF113355.toInt()
        val local = 0xFF557799.toInt()
        val values = mutableMapOf<String, Any>(
            config.ENABLED to true,
            role.key to global,
            role.keyFor(app) to local,
        )
        val p = prefs(values)
        assertEquals(config.INHERIT, config.mode(p, app))
        assertTrue(config.enabled(p, app))
        assertEquals(mapOf(role to global), config.effective(p, app))
        values[config.modeKey(app)] = config.OFF
        assertFalse(config.enabled(p, app))
        assertTrue(config.effective(p, app).isEmpty())
        values[config.modeKey(app)] = config.ON
        assertTrue(config.enabled(p, app))
        assertEquals(mapOf(role to local), config.effective(p, app))
        assertEquals(mapOf(role to global), config.effective(p, "com.android.settings"))
        values[config.modeKey(app)] = config.INHERIT
        assertEquals(mapOf(role to global), config.effective(p, app))
        assertEquals(local, values[role.keyFor(app)])
    }

    @Test fun explicitAppPaletteRetainsOriginalForUnsetRolesAndIsIndependentOfGlobalToggle() {
        val config = MiuixPaletteConfig
        val role = config.entries.first()
        val app = "com.android.contacts"
        val values = mutableMapOf<String, Any>(
            config.ENABLED to true,
            role.key to 0xFF113355.toInt(),
            config.modeKey(app) to config.ON,
        )
        val p = prefs(values)
        assertTrue(config.enabled(p, app))
        assertTrue(config.effective(p, app).isEmpty())
        values[config.ENABLED] = false
        assertTrue(config.enabled(p, app))
        assertFalse(config.enabled(p, "com.android.settings"))
        assertTrue(config.effective(p, app).isEmpty())
    }

    @Test fun onlyRelevantPalettePreferencesInvalidateScopedSnapshot() {
        val config = MiuixPaletteConfig
        val app = "com.android.calendar"
        val other = "com.android.contacts"
        val role = config.entries.first()
        assertTrue(config.affects(null, app))
        assertTrue(config.affects(config.ENABLED, app))
        assertTrue(config.affects(role.key, app))
        assertTrue(config.affects(role.keyFor(app), app))
        assertTrue(config.affects(config.modeKey(app), app))
        assertFalse(config.affects(role.keyFor(other), app))
        assertFalse(config.affects(config.modeKey(other), app))
    }
}
