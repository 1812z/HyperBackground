package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.BackgroundModes
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.config.StartupBackgroundPrefetch
import com.ciallo.hyperbackground.hook.appearance.SettingsThemeOverride
import com.ciallo.hyperbackground.hook.appearance.TextColorOverride

import android.content.SharedPreferences
import com.ciallo.hyperbackground.hook.runtime.StartupTiming
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import android.os.SystemClock
import android.app.Application
import com.ciallo.hyperbackground.hook.targets.health.HealthHomePolicy
import com.ciallo.hyperbackground.hook.targets.health.HealthHomeWallpaper
import com.ciallo.hyperbackground.hook.targets.mihome.MiHomePolicy
import com.ciallo.hyperbackground.hook.targets.mihome.MiHomeWallpaper
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.MaterialHookInstaller
import com.ciallo.hyperbackground.appearance.MiuixComposeScopePolicy
import com.ciallo.hyperbackground.hook.targets.calendar.CalendarHooks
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
        val health = param.packageName == HealthHomePolicy.PACKAGE
        if (health && !HealthHomePolicy.ownsProcess(param.packageName, Application.getProcessName())) return
        val miHome = param.packageName == MiHomePolicy.PACKAGE
        if (miHome && !MiHomePolicy.isMainProcess(param.packageName, Application.getProcessName())) return
        val began = SystemClock.elapsedRealtimeNanos()
        val preferences = getRemotePreferences(BackgroundContract.PREFS)
        HookRuntime.initialize(this, preferences, param.packageName)
        StartupTiming.initialize(preferences.getBoolean(BackgroundContract.DEBUG, false), began)
        StartupTiming.finish("remote_config", began)
        if (param.packageName == BackgroundContract.PACKAGE_SETTINGS) {
            runCatching { StartupBackgroundPrefetch.requestSettings() }
        }
        VerifiedMethodCache.initialize(param.applicationInfo)
        if (health) {
            HealthHomeWallpaper.install(param.defaultClassLoader)
            return
        }

        if (miHome) {
            MiHomeWallpaper.install(param.defaultClassLoader)
            return
        }
        configListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == BackgroundContract.DEBUG)
                StartupTiming.enabled = preferences.getBoolean(BackgroundContract.DEBUG, false)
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
        val allowMiuixCompose = MiuixComposeScopePolicy.allows(param.packageName,
            MiuixComposeScopePolicy.isSystem(param.applicationInfo.flags))
        installHooks(param.packageName, param.defaultClassLoader, allowMiuixCompose)
        StartupTiming.finish("package_hooks", began)
    }

    private fun installHooks(packageName: String?, classLoader: ClassLoader, allowMiuixCompose: Boolean) {
        StartupTiming.measure("lifecycle_hooks") { FrameworkLifecycleHooks.install(packageName, classLoader) }
        StartupTiming.measure("appearance_hooks") {
            SettingsThemeOverride.install(packageName)
            TextColorOverride.installIfEnabled()
        }
        StartupTiming.measure("target_hooks") {
            com.ciallo.hyperbackground.hook.background.layer.FragmentPageFills.install(packageName, classLoader)
            when (packageName) {
                BackgroundContract.PACKAGE_SETTINGS -> SettingsHooks.install(classLoader)
                BackgroundContract.PACKAGE_CONTACTS -> ContactsHooks.install(classLoader)
                BackgroundContract.PACKAGE_CALENDAR -> CalendarHooks.install(classLoader)
                BackgroundContract.PACKAGE_MMS -> MessagingHooks.install(classLoader)
            }
        }
        StartupTiming.measure("material_domain_install") { materials.install(classLoader, allowMiuixCompose) }
    }
}
