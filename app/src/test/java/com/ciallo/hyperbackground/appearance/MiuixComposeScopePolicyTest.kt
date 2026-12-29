package com.ciallo.hyperbackground.appearance

import android.content.pm.ApplicationInfo
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.targets.health.HealthHomePolicy
import com.ciallo.hyperbackground.hook.targets.mihome.MiHomePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiuixComposeScopePolicyTest {
    @Test fun onlyKnownUserAppsAreEligible() {
        val thirdParty = "example.user.app"
        assertTrue(MiuixComposeScopePolicy.allows(thirdParty, MiuixComposeScopePolicy.isSystem(0)))
        for (flags in listOf(ApplicationInfo.FLAG_SYSTEM, ApplicationInfo.FLAG_UPDATED_SYSTEM_APP,
            ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) {
            assertFalse(MiuixComposeScopePolicy.allows(thirdParty, MiuixComposeScopePolicy.isSystem(flags)))
        }
        assertFalse(MiuixComposeScopePolicy.allows(thirdParty, null))
        assertFalse(MiuixComposeScopePolicy.allows(null, false))
    }

    @Test fun declaredAndSpecialTargetsRemainExcludedEvenWhenInstalledAsUserApps() {
        val declared = BuildConfig.DECLARED_SCOPE_PACKAGES.split(',')
        assertTrue(declared.contains("com.duokan.phone.remotecontroller"))
        assertTrue(declared.contains(BuildConfig.APPLICATION_ID))
        for (pkg in declared + listOf(BackgroundContract.PACKAGE_HOME,
            BackgroundContract.PACKAGE_POWER_KEEPER, HealthHomePolicy.PACKAGE, MiHomePolicy.PACKAGE)) {
            assertFalse(pkg, MiuixComposeScopePolicy.allows(pkg, false))
        }
    }
}
