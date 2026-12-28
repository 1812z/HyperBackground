package com.ciallo.hyperbackground.hook.appearance

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundModes
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.log

/** Only the injected process sees the overridden resource configuration. Never persist
 * an application night mode through UiModeManager: the host's state outlives our module.
 * Android merges this sparse override on its normal resource/configuration updates.
 */
internal object SettingsThemeOverride {
    @JvmStatic
    fun install(packageName: String?) {
        MiuixPaletteHook.install(packageName)
        if (packageName.isNullOrEmpty()) return

        try {
            // Application-context users (including MIUIX caches) also need the selected qualifiers.
            hookMethod(Application::class.java, "attach", Context::class.java, before = {
                val base = args[0] as? Context ?: return@hookMethod
                val configured = wrap(base, packageName)
                args[0] = configured
                // Existing attach hook: no new framework hook or UI-thread media decoding.
                runCatching {
                    com.ciallo.hyperbackground.hook.background.config.StartupBackgroundPrefetch.request(configured, packageName)
                }
            })
        } catch (error: Throwable) {
            log("[HyperBackground] Application theme context hook failed: $error")
        }

        try {
            // Activities have independent Resources. Do not mutate their shared ResourcesImpl.
            hookMethod(Activity::class.java, "attachBaseContext", Context::class.java, before = {
                val base = args[0] as? Context ?: return@hookMethod
                args[0] = wrap(base, packageName)
            })
        } catch (error: Throwable) {
            log("[HyperBackground] Activity theme context hook failed: $error")
        }
    }

    private fun wrap(base: Context, packageName: String): Context = try {
        if (base.packageName != packageName) base else {
            val prefs = HookRuntime.preferences()
            val mode = BackgroundModes.readTheme(
                prefs, packageName, prefs.getBoolean(BackgroundContract.UNIFIED, false),
            )
            val uiModeOverride = if (mode == BackgroundContract.SETTINGS_THEME_DARK ||
                mode == BackgroundContract.SETTINGS_THEME_LIGHT) localUiMode(base.resources.configuration.uiMode, mode) else null
            if (uiModeOverride == null) base else {
                // Keep the current UI type but do not pin locale, screen size, density or font scale.
                val override = Configuration().apply {
                    uiMode = uiModeOverride
                }
                base.createConfigurationContext(override)
            }
        }
    } catch (error: Throwable) {
        log("[HyperBackground] local theme override failed: $error")
        base
    }
}

internal fun localUiMode(current: Int, mode: Int): Int? {
    val night = when (mode) {
        BackgroundContract.SETTINGS_THEME_DARK -> Configuration.UI_MODE_NIGHT_YES
        BackgroundContract.SETTINGS_THEME_LIGHT -> Configuration.UI_MODE_NIGHT_NO
        else -> return null
    }
    return (current and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
}
