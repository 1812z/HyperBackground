package com.ciallo.hyperbackground.background.config

import android.content.SharedPreferences
import com.ciallo.hyperbackground.hook.targets.settings.DeviceHookPolicy
import com.ciallo.hyperbackground.background.config.BackgroundContract as C
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode.*
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class BackgroundSourcePolicyTest {
    private val data = mutableMapOf<String, Any>()
    private val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, a ->
        when (m.name) {
            "contains" -> a!![0] in data
            "getAll" -> data.toMap()
            "getInt", "getString", "getLong", "getBoolean", "getStringSet" -> data[a!![0]] ?: a[1]
            "edit" -> Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { editor, call, args ->
                when (call.name) {
                    "putBoolean", "putString" -> { data[args!![0] as String] = args[1]; editor }
                    "commit" -> true
                    else -> error(call.name)
                }
            }
            else -> error(m.name)
        }
    } as SharedPreferences

    private fun set(slot: String, mode: BackgroundSourceMode) { data[BackgroundSources.key(slot)] = mode.name }
    private fun calendar() = C.query(prefs, C.PACKAGE_CALENDAR, C.CALENDAR)

    @Test fun inheritedWallpaperNeedsShaderHooksWithoutOwningTheDeviceBackground() {
        assertFalse(DeviceHookPolicy.needsShaderHooks(prefs))
        set(C.GLOBAL, RANDOM)
        assertTrue(DeviceHookPolicy.needsShaderHooks(prefs))
        assertFalse(DeviceHookPolicy.background(prefs))
        set(C.appSlot(C.PACKAGE_SETTINGS), DEFAULT)
        assertFalse(DeviceHookPolicy.needsShaderHooks(prefs))
        set(C.DEVICE, CUSTOM)
        assertTrue(DeviceHookPolicy.needsShaderHooks(prefs))
        assertTrue(DeviceHookPolicy.background(prefs))
    }

    @Test fun cleanSettingsHaveNoConsumersAndChildrenFollowFutureGlobalSelection() {
        BackgroundSources.migrate(prefs, emptySet())
        assertEquals(DEFAULT, BackgroundSources.read(prefs, C.GLOBAL))
        assertEquals(INHERIT, BackgroundSources.read(prefs, C.CALENDAR))
        assertTrue(BackgroundSources.consumers(prefs).isEmpty())
        data[C.SIZE_PREFIX + C.GLOBAL] = 90L
        assertFalse(calendar().exists)
        set(C.GLOBAL, CUSTOM)
        assertEquals(C.GLOBAL, calendar().slot)
        assertEquals(90L, calendar().size)
        set(C.GLOBAL, RANDOM)
        assertEquals(setOf(C.GLOBAL), BackgroundSources.consumers(prefs))
        assertTrue(calendar().random)
        assertFalse(calendar().exists)
    }

    @Test fun scopedAppsUseTheSameSlotInSettingsAndTheHost() {
        BackgroundSources.migrate(prefs, emptySet())
        val first = "com.example.first"
        val second = "com.example.second"
        val slot = C.settingsSlotForApp(first)
        set(C.GLOBAL, CUSTOM)
        data[C.SIZE_PREFIX + C.GLOBAL] = 90L
        assertEquals(INHERIT, BackgroundSources.read(prefs, slot))
        assertEquals(90L, C.query(prefs, first, C.GLOBAL).size)
        set(slot, CUSTOM)
        data[C.SIZE_PREFIX + slot] = 12L
        assertEquals(12L, C.query(prefs, first, C.GLOBAL).size)
        assertEquals(90L, C.query(prefs, second, C.GLOBAL).size)
        set(slot, DEFAULT)
        assertFalse(C.query(prefs, first, C.GLOBAL).exists)
        data[C.UNIFIED] = true
        assertEquals(90L, C.query(prefs, first, C.GLOBAL).size)
        assertEquals(DEFAULT, BackgroundSources.read(prefs, slot))
        assertEquals(C.HOME, C.settingsSlotForApp(C.PACKAGE_SETTINGS))
        assertEquals(C.CONTACTS, C.settingsSlotForApp(C.PACKAGE_CONTACTS))
        assertEquals(C.MMS, C.settingsSlotForApp(C.PACKAGE_MMS))
        assertEquals(C.CALENDAR, C.settingsSlotForApp(C.PACKAGE_CALENDAR))
    }

    @Test fun explicitDefaultNeverRendersOldMediaOrAnotherSlotsImage() {
        data[C.SIZE_PREFIX + C.GLOBAL] = 70L
        data[C.SIZE_PREFIX + C.CALENDAR] = 30L
        data[C.UI_RANDOM_BG_ENABLED] = true
        data[C.UI_RANDOM_BG_SLOTS] = setOf(C.CALENDAR)
        BackgroundSources.migrate(prefs, emptySet())
        set(C.CALENDAR, DEFAULT)
        assertFalse(calendar().exists)
        assertTrue(BackgroundSources.consumers(prefs).isEmpty())
        data[C.UNIFIED] = true
        assertEquals(70L, calendar().size)
        data[C.UNIFIED] = false
        assertFalse(calendar().exists)
        assertEquals(DEFAULT, BackgroundSources.read(prefs, C.CALENDAR))
    }

    @Test fun independentSelectedConsumersReuseAnAlreadyPublishedImage() {
        BackgroundSources.migrate(prefs, emptySet())
        val batch = C.sharedSlots.first()
        data[C.GENERATION] = batch
        data[C.RANDOM_SIZE_PREFIX + batch] = 44L
        data[C.PARTICIPANTS] = setOf(C.HOME) // Calendar was not in the previous publication.
        set(C.HOME, RANDOM)
        set(C.CALENDAR, RANDOM)
        assertEquals(batch, calendar().slot)
        assertEquals(44L, calendar().size)
        assertEquals(batch, C.query(prefs, C.PACKAGE_SETTINGS, C.HOME).slot)
        assertEquals(setOf(C.CALENDAR, C.HOME), BackgroundSources.consumers(prefs))
        data[C.UNIFIED] = true
        assertTrue(BackgroundSources.consumers(prefs).isEmpty())
        assertFalse(calendar().exists)
    }

    @Test fun migrationIsOneTimeAndPreservesPinnedAndManualMediaWithoutFetching() {
        data[C.UI_RANDOM_BG_ENABLED] = true
        data[C.UI_RANDOM_BG_SLOTS] = setOf(C.CALENDAR)
        data[C.UI_RANDOM_BG_PINNED] = setOf(C.CALENDAR)
        data[C.RANDOM_SIZE_PREFIX + C.CALENDAR] = 31L
        data[C.GENERATION] = C.sharedSlots.first()
        data[C.RANDOM_SIZE_PREFIX + C.sharedSlots.first()] = 78L
        BackgroundSources.migrate(prefs, setOf(C.GLOBAL))
        assertTrue(BackgroundSources.frozen(prefs, C.CALENDAR))
        assertEquals(31L, calendar().size)
        assertTrue(BackgroundSources.consumers(prefs).isEmpty())
        assertEquals(CUSTOM, BackgroundSources.read(prefs, C.GLOBAL))
        data[C.UI_RANDOM_BG_ENABLED] = false
        data[C.UI_RANDOM_BG_SLOTS] = emptySet<String>()
        BackgroundSources.migrate(prefs, emptySet())
        assertEquals(RANDOM, BackgroundSources.read(prefs, C.CALENDAR))
        assertEquals(31L, calendar().size)
    }

    @Test fun disabledOldProviderDoesNotTurnDormantRandomFilesIntoActiveConsumers() {
        data[C.UI_RANDOM_BG_ENABLED] = false
        data[C.UI_RANDOM_BG_SLOTS] = setOf(C.CALENDAR)
        data[C.RANDOM_SIZE_PREFIX + C.CALENDAR] = 50L
        data[C.SIZE_PREFIX + C.CALENDAR] = 20L
        BackgroundSources.migrate(prefs, emptySet())
        assertEquals(CUSTOM, BackgroundSources.read(prefs, C.CALENDAR))
        assertEquals(20L, calendar().size)
        assertFalse(calendar().random)
        assertTrue(BackgroundSources.consumers(prefs).isEmpty())
    }
}
