package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundModes

import android.content.SharedPreferences
import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.background.config.missingLegacyPreferences
import java.lang.reflect.Proxy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackgroundConfigurationTest {
    private val c = BackgroundContract
    private val music = "com.example.music"
    private val weather = "com.example.weather"
    private fun prefs(values: Map<String, Any>): SharedPreferences = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(SharedPreferences::class.java),
    ) { _, method, args ->
        when (method.name) {
            "contains" -> args!![0] in values
            "getString", "getStringSet", "getLong", "getInt", "getBoolean" ->
                values[args!![0]] ?: args[1]
            else -> error("Unexpected preference access: ${method.name}")
        }
    } as SharedPreferences

    @Test fun packageModesOverrideOnlyTheirOwnLegacyDefaults() {
        val config = prefs(mapOf(c.FONT_MODE to 2, c.SETTINGS_THEME_MODE to 1, c.CONTACTS_THEME_MODE to 2,
            BackgroundModes.themeKey(music) to 0, BackgroundModes.fontKey(music) to 1))
        assertEquals(0, BackgroundModes.readTheme(config, music))
        assertEquals(1, BackgroundModes.readFont(config, music))
        assertEquals(2, BackgroundModes.readFont(config, weather))
        assertEquals(2, BackgroundModes.readTheme(config, c.PACKAGE_CONTACTS))
        assertEquals(1, BackgroundModes.readTheme(config, music, unified = true))
        assertEquals(2, BackgroundModes.readFont(config, music, unified = true))
    }

    @Test fun onePublishedGenerationIsSharedWithoutReplacingPinnedOrManualMedia() {
        val a = c.appSlot(music)
        val b = c.appSlot(weather)
        val pinned = c.appSlot("com.example.pinned")
        val batch = c.sharedSlots.first()
        val values = mapOf(c.UI_RANDOM_BG_ENABLED to true, c.UI_RANDOM_BG_SLOTS to setOf(a, b, pinned),
            c.GENERATION to batch, c.PARTICIPANTS to setOf(a, b), c.RANDOM_SIZE_PREFIX + batch to 120L,
            c.RANDOM_SIZE_PREFIX + pinned to 15L, c.SIZE_PREFIX + c.GLOBAL to 9L,
            c.SIZE_PREFIX + a to 30L)
        val published = prefs(values)
        for (pkg in listOf(music, weather)) {
            val src = c.query(published, pkg, c.GLOBAL)
            assertEquals(batch, src.slot)
            assertEquals(120L, src.size)
            assertTrue(src.random)
        }
        assertEquals(pinned, c.query(published, "com.example.pinned", c.GLOBAL).slot)
        val off = prefs(values + (c.UI_RANDOM_BG_ENABLED to false))
        assertEquals(30L, c.query(off, music, c.GLOBAL).size)
        assertEquals(c.GLOBAL, c.query(off, weather, c.GLOBAL).slot)
        assertEquals(c.GLOBAL, c.query(prefs(values + (c.UNIFIED to true)), music, c.GLOBAL).slot)
        assertEquals(c.CONTACTS_DIALPAD, c.query(prefs(values + (c.UNIFIED to true)), c.PACKAGE_CONTACTS, c.CONTACTS_DIALPAD).slot)
    }

    @Test fun legacyMigrationPreservesExistingValuesAndNamespacesProfile() {
        val missing = missingLegacyPreferences(setOf("enabled", "profile_model"),
            mapOf("enabled" to true, "image_version" to 82L),
            mapOf("model" to "old", "enabled" to false, "memory" to "12G"))
        assertEquals(mapOf("image_version" to 82L, "profile_enabled" to false, "profile_memory" to "12G"), missing)
    }

    @Test fun oldKeysAndDarkOverridesSurviveClipboardRoundTrip() {
        val light = SoftGlassParams(blurRadiusDp = 8, refraction = 7.0, highlight = false)
        val dark = light.copy(shapeEdgeWidth = -7.0, shapeEdgePower = 11.0, reflectionLighten = -18.0)
        val old = light.encodeSoftGlass().split('|').take(14).joinToString("|")
        assertEquals(light, decodeSoftGlass(old))
        val settings = SettingsAppearanceSettings(lightSoftGlass = light, darkSoftGlass = dark, cardDarkFollowsLight = false)
        val json = JSONObject(CardConfigCodec.encode(settings))
        val lightJson = json.getJSONObject("card").getJSONObject("lightSoftGlass")
        lightJson.remove("shapeEdgePower")
        lightJson.put("shapeEdgeWidth", "NaN")
        lightJson.put("reflectionLighten", 2000)
        val imported = CardConfigCodec.decode(json.toString())
        assertEquals(light.copy(reflectionLighten = 50.0), imported.lightSoftGlass)
        assertEquals(dark, imported.darkSoftGlass)
        assertFalse(imported.cardDarkFollowsLight)
    }
}
