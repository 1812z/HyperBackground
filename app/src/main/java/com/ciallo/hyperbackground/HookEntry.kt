package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundModes
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.appearance.SettingsThemeOverride
import com.ciallo.hyperbackground.hook.appearance.TextColorOverride

import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.MaterialHookInstaller
import com.ciallo.hyperbackground.hook.targets.contacts.ContactsHooks
import com.ciallo.hyperbackground.hook.targets.messaging.MessagingHooks
import com.ciallo.hyperbackground.hook.targets.settings.SettingsHooks
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/** Stable libxposed entry point; feature registration belongs to its target package. */
class HookEntry : XposedModule() {
    private val materials = MaterialHookInstaller()
    private var configListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (!param.isFirstPackage) return
        val preferences = getRemotePreferences(BackgroundContract.PREFS)
        HookRuntime.initialize(this, preferences, param.packageName)
        configListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (BackgroundModes.affectsFont(key)) {
                TextColorOverride.invalidateConfig()
                TextColorOverride.installIfEnabled()
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(configListener)
        log(
            Log.INFO, "HyperBackground",
            "Injected package=${param.packageName} version=${BuildConfig.VERSION_NAME}",
        )
        installHooks(param.packageName, param.defaultClassLoader)
    }

    private fun installHooks(packageName: String?, classLoader: ClassLoader) {
        FrameworkLifecycleHooks.install(packageName, classLoader)
        SettingsThemeOverride.install(packageName)
        TextColorOverride.installIfEnabled()

        when (packageName) {
            BackgroundContract.PACKAGE_SETTINGS -> SettingsHooks.install(classLoader)
            BackgroundContract.PACKAGE_CONTACTS -> ContactsHooks.install(classLoader)
            BackgroundContract.PACKAGE_MMS -> MessagingHooks.install(classLoader)
        }
        materials.install(classLoader)
    }
}
