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
            "getInt" -> values[args!![0]] ?: args[1]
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
}
