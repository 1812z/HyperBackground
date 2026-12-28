package com.ciallo.hyperbackground.hook.targets.health

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthHomePolicyTest {
    @Test fun verifiedGridCellRejectsChartsButtonsAndOtherContainers() {
        val d = 2.8125f
        // Geometry captured from the actual two-column HealthCardGrid native wrappers.
        assertTrue(HealthHomePolicy.isGridCell(1080, d, 34, 491, 647, 491, 619))
        assertTrue(HealthHomePolicy.isGridCell(1080, d, 555, 491, 647, 491, 618))
        assertFalse(HealthHomePolicy.isGridCell(1080, d, 34, 1012, 185, 1012, 146))
        assertFalse(HealthHomePolicy.isGridCell(1080, d, 34, 491, 180, 491, 150))
        assertFalse(HealthHomePolicy.isGridCell(1080, d, 34, 491, 647, 350, 619))
        for (c in listOf(0xffffffff, 0xfff2f2f2, 0xff1c1c1e, 0xff2c2c2e))
            assertTrue(HealthHomePolicy.isGridCardColor(c.toInt()))
        assertFalse(HealthHomePolicy.isGridCardColor(0xff3482ff.toInt()))
        assertFalse(HealthHomePolicy.isGridCardColor(0xfff6f7f9.toInt()))
        assertFalse(HealthHomePolicy.isHealthOuterColor(0xfff6f7f9.toInt()))
        assertTrue(HealthHomePolicy.isHealthOuterColor(0xffffffff.toInt()))
    }
    @Test fun rnAsyncScrollShellAcceptsOnlyVerifiedColorsAndViewport() {
        assertTrue(HealthHomePolicy.isHealthContentColor(0xfff6f7f9.toInt()))
        assertTrue(HealthHomePolicy.isHealthContentColor(0xff000000.toInt()))
        assertFalse(HealthHomePolicy.isHealthContentColor(0xffffffff.toInt()))
        assertFalse(HealthHomePolicy.isHealthContentColor(0xff3482ff.toInt()))
        assertTrue(HealthHomePolicy.isScrollBranch(100, 200, 100, 140))
        assertFalse(HealthHomePolicy.isScrollBranch(100, 200, 100, 30))
        assertTrue(HealthHomePolicy.isScrollContent(100, 150, 100, 600))
        assertFalse(HealthHomePolicy.isScrollContent(100, 150, 80, 600))
        assertFalse(HealthHomePolicy.isScrollContent(100, 150, 100, 50))
    }
    @Test fun rnPageRejectsAccentAndCardSize() {
        assertTrue(HealthHomePolicy.isNeutralOpaque(0xfffafafa.toInt()))
        assertTrue(HealthHomePolicy.isNeutralOpaque(0xff171717.toInt()))
        assertFalse(HealthHomePolicy.isNeutralOpaque(0x00ffffff))
        assertFalse(HealthHomePolicy.isNeutralOpaque(0xff3482ff.toInt()))
        assertTrue(HealthHomePolicy.fillsViewport(100, 200, 100, 200))
        assertFalse(HealthHomePolicy.fillsViewport(100, 200, 99, 80))
        assertFalse(HealthHomePolicy.fillsViewport(100, 200, 110, 210))
    }
    @Test fun onlyMainProcess() {
        val p = HealthHomePolicy.PACKAGE
        assertTrue(HealthHomePolicy.ownsProcess(p, p))
        assertFalse(HealthHomePolicy.ownsProcess(p, "$p:service"))
        assertFalse(HealthHomePolicy.ownsProcess("com.xiaomi.hm.health", p))
    }
    @Test fun onlyNonSecureNativeHome() {
        assertTrue(HealthHomePolicy.ownsHome(HealthHomePolicy.HOME, false))
        assertFalse(HealthHomePolicy.ownsHome(HealthHomePolicy.HOME, true))
        for (name in listOf("com.xiaomi.fitness.login.SplashActivity", "com.xiaomi.fitness.login.ad.SplashAdActivity", "PluginActivity", null))
            assertFalse(HealthHomePolicy.ownsHome(name, false))
    }
    @Test fun rejectsReactContainersAndPartialNativeMatches() {
        fun owns(type: String = HealthHomePolicy.COORDINATOR, parent: String = HealthHomePolicy.SWIPE,
                 id: String = "coordinatorLayout", parentId: String = "swipe_container",
                 bar: Boolean = true, frame: Boolean = true) = HealthHomePolicy.ownsSurface(type, id, parent, parentId, bar, frame)
        assertTrue(owns())
        assertFalse(owns(type = "com.facebook.react.views.view.ReactViewGroup"))
        assertFalse(owns(parent = "com.facebook.react.ReactRootView"))
        assertFalse(owns(id = "content"))
        assertFalse(owns(parentId = "content"))
        assertFalse(owns(bar = false))
        assertFalse(owns(frame = false))
    }
}