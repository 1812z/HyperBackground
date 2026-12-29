package com.ciallo.hyperbackground.hook.targets.settings

import android.content.SharedPreferences
import com.ciallo.hyperbackground.background.config.BackgroundContract as C
import com.ciallo.hyperbackground.background.config.BackgroundSources
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode
import com.ciallo.hyperbackground.hook.common.logHookError

internal object DeviceHookPolicy {
    // Remote preferences keep weak listeners. Retain each independent installer until first use.
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    fun background(p: SharedPreferences): Boolean {
        val choice = BackgroundSources.resolve(p, C.DEVICE)
        return choice.owner == C.DEVICE && choice.mode != BackgroundSourceMode.DEFAULT
    }

    fun needsShaderHooks(p: SharedPreferences) = background(p) ||
        BackgroundSources.resolve(p, BackgroundSources.requestSlot(C.PACKAGE_SETTINGS, C.GLOBAL)).mode != BackgroundSourceMode.DEFAULT

    fun logo(p: SharedPreferences) = p.getInt("logo_mode", 0) != 0

    fun appearance(p: SharedPreferences) = p.getBoolean("device_enabled", false) ||
        p.getInt("device_interface_style", 0) != 0 || logo(p)

    fun whenEnabled(p: SharedPreferences, enabled: (SharedPreferences) -> Boolean, install: () -> Unit) {
        val listener = object : SharedPreferences.OnSharedPreferenceChangeListener {
            @Synchronized
            override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
                if (!enabled(p) || !synchronized(listeners) { listeners.remove(this) }) return
                p.unregisterOnSharedPreferenceChangeListener(this)
                runCatching(install).onFailure { logHookError("install device hooks", it) }
            }
        }
        synchronized(listeners) { listeners.add(listener) }
        p.registerOnSharedPreferenceChangeListener(listener)
        listener.onSharedPreferenceChanged(p, null)
    }
}
