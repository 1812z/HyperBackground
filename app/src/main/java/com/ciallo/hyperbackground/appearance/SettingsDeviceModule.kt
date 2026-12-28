package com.ciallo.hyperbackground.appearance

import com.ciallo.hyperbackground.hook.targets.settings.device.SettingsDeviceHooks
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/** Stable libxposed loader entry; Settings-specific hooks live under their target. */
class SettingsDeviceModule : XposedModule() {
    override fun onPackageLoaded(param: PackageLoadedParam) {
        SettingsDeviceHooks(this).onPackageLoaded(param)
    }
}