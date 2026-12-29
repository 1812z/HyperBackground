package com.ciallo.hyperbackground.appearance

import android.content.pm.ApplicationInfo
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.targets.health.HealthHomePolicy
import com.ciallo.hyperbackground.hook.targets.mihome.MiHomePolicy

/** Generic Compose adaptation must not compete with the built-in target integrations. */
internal object MiuixComposeScopePolicy {
    private val declaredPackages = BuildConfig.DECLARED_SCOPE_PACKAGES.split(',').toSet()
    private val specialTargets = setOf(HealthHomePolicy.PACKAGE, MiHomePolicy.PACKAGE)

    fun isSystem(flags: Int): Boolean =
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    fun allows(packageName: String?, isSystem: Boolean?): Boolean =
        !packageName.isNullOrBlank() && isSystem == false &&
            packageName !in declaredPackages && !BackgroundContract.isSupportedPackage(packageName) &&
            packageName !in specialTargets
}
