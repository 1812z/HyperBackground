package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundModes

import android.content.SharedPreferences
import com.ciallo.hyperbackground.hook.targets.settings.DeviceHookPolicy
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

    @Test fun deviceHooksRespectIndependentSettings() {
        val off = prefs(emptyMap())
        assertFalse(DeviceHookPolicy.background(off))
        assertFalse(DeviceHookPolicy.appearance(off))
        assertFalse(DeviceHookPolicy.logo(off))
        val custom = mapOf("background_source:device" to "CUSTOM")
        assertTrue(DeviceHookPolicy.background(prefs(custom)))
        assertFalse(DeviceHookPolicy.background(prefs(custom + (c.UNIFIED to true))))
        assertTrue(DeviceHookPolicy.background(prefs(mapOf("background_source:device" to "RANDOM"))))
        assertTrue(DeviceHookPolicy.appearance(prefs(mapOf("device_interface_style" to 1))))
        assertTrue(DeviceHookPolicy.appearance(prefs(mapOf("device_enabled" to true))))
        assertTrue(DeviceHookPolicy.logo(prefs(mapOf("logo_mode" to 1))))
    }

    @Test fun deviceHooksInstallOnceOnLiveEnable() {
        var enabled = false
        var installs = 0
        val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()
        val p = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> listeners.add(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                "unregisterOnSharedPreferenceChangeListener" -> listeners.remove(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener)
                else -> error(method.name)
            }
        } as SharedPreferences
        DeviceHookPolicy.whenEnabled(p, { enabled }) { installs++ }
        val listener = listeners.single()
        listener.onSharedPreferenceChanged(p, null)
        assertEquals(0, installs)
        enabled = true
        repeat(3) { listener.onSharedPreferenceChanged(p, "profile_enabled") }
        assertEquals(1, installs)
        assertTrue(listeners.isEmpty())
        DeviceHookPolicy.whenEnabled(p, { enabled }) { installs++ }
        assertEquals(2, installs)
        assertTrue(listeners.isEmpty())
    }

    @Test fun packageModesOverrideOnlyTheirOwnLegacyDefaults() {
        val config = prefs(mapOf(c.FONT_MODE to 2, c.SETTINGS_THEME_MODE to 1, c.CONTACTS_THEME_MODE to 2,
            BackgroundModes.themeKey(music) to 0, BackgroundModes.fontKey(music) to 1))
        assertEquals(0, BackgroundModes.readTheme(config, music))
        assertEquals(1, BackgroundModes.readFont(config, music))
        assertEquals(2, BackgroundModes.readFont(config, weather))
        assertEquals(2, BackgroundModes.readTheme(config, c.PACKAGE_CONTACTS))
        assertEquals(0, BackgroundModes.readTheme(config, music, unified = true))
        assertEquals(1, BackgroundModes.readFont(config, music, unified = true))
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

    @Test fun calendarKeepsOldAppMediaAndFallsBackToGlobalWithoutAnOverride() {
        assertTrue(c.isSupportedPackage(c.PACKAGE_CALENDAR))
        assertEquals(c.appSlot(c.PACKAGE_CALENDAR), c.CALENDAR)
        assertEquals("background_app_com.android.calendar.bin", c.remoteMediaName(c.CALENDAR))
        val global = mapOf<String, Any>(c.SIZE_PREFIX + c.GLOBAL to 19L, c.FONT_MODE to 1, c.SETTINGS_THEME_MODE to 2)
        fun source(values: Map<String, Any>) = c.query(prefs(values), c.PACKAGE_CALENDAR, c.CALENDAR)
        val inherited = source(global)
        assertEquals(c.GLOBAL, inherited.slot)
        assertEquals(19L, inherited.size)
        assertEquals(1, inherited.fontMode)
        assertEquals(2, inherited.settingsThemeMode)
        val override = global + mapOf<String, Any>(c.SIZE_PREFIX + c.CALENDAR to 23L,
            c.OPACITY_PREFIX + c.CALENDAR to 87, BackgroundModes.themeKey(c.PACKAGE_CALENDAR) to 0)
        val scoped = source(override)
        assertEquals(c.CALENDAR, scoped.slot)
        assertEquals(23L, scoped.size)
        assertEquals(87, scoped.opacity)
        assertEquals(0, scoped.settingsThemeMode)
        assertEquals(c.GLOBAL, source(override + (c.UNIFIED to true)).slot)
    }

    @Test fun calendarSharesRotationWithoutDuplicatingFilesAndHonorsPinnedSnapshot() {
        val batch = c.sharedSlots.last()
        val active = mapOf(c.UI_RANDOM_BG_ENABLED to true, c.GENERATION to batch,
            c.UI_RANDOM_BG_SLOTS to setOf(c.CALENDAR, c.CONTACTS),
            c.PARTICIPANTS to setOf(c.CALENDAR, c.CONTACTS), c.RANDOM_SIZE_PREFIX + batch to 123L)
        val src = c.query(prefs(active), c.PACKAGE_CALENDAR, c.CALENDAR)
        assertTrue(src.random)
        assertEquals(c.query(prefs(active), c.PACKAGE_CONTACTS, c.CONTACTS).slot, src.slot)
        assertEquals(batch, src.slot)
        val pinned = active + mapOf(c.UI_RANDOM_BG_PINNED to setOf(c.CALENDAR),
            c.PARTICIPANTS to setOf(c.CONTACTS), c.RANDOM_SIZE_PREFIX + c.CALENDAR to 91L)
        val snapshot = c.query(prefs(pinned), c.PACKAGE_CALENDAR, c.CALENDAR)
        assertEquals(91L, snapshot.size)
        assertEquals("background_app_com.android.calendar.random.bin", c.remoteMediaName(snapshot.slot, snapshot.random))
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

