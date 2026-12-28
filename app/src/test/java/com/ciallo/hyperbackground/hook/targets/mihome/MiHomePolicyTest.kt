package com.ciallo.hyperbackground.hook.targets.mihome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiHomePolicyTest {
    @Test fun onlyMainProcessOwnsWallpaper() {
        val p = MiHomePolicy.PACKAGE
        assertTrue(MiHomePolicy.isMainProcess(p, p))
        for (process in listOf(null, "", "$p:plugin0", "$p:plugin1", "$p:camera", "$p:widgetControl"))
            assertFalse(MiHomePolicy.isMainProcess(p, process))
        assertFalse(MiHomePolicy.isMainProcess("other", p))
    }
    @Test fun secondaryActivitiesAreNeverOwned() {
        assertTrue(MiHomePolicy.isHome(MiHomePolicy.HOME))
        assertFalse(MiHomePolicy.isHome(MiHomePolicy.HOME + "Proxy"))
        assertFalse(MiHomePolicy.isHome("com.xiaomi.smarthome.device.DeviceActivity"))
    }

    @Test fun neutralFillPreservesNativeStateColorsAndInvisibleFills() {
        for (color in listOf(0xfffefefe, 0xff202122, 0x80f0f5f8))
            assertTrue(MiHomePolicy.isNeutralFill(color.toInt()))
        for (color in listOf(0xff3482ff, 0xff11bb66, 0xfff03030, 0x00ffffff, 0x20ffffff))
            assertFalse(MiHomePolicy.isNeutralFill(color.toInt()))
    }

    @Test fun nativeBlurDoesNotStackSecondSurface() {
        val white = 0xfffefefe.toInt()
        val blue = 0xff3482ff.toInt()
        assertFalse(MiHomePolicy.acceptNeutralFill(0, white, true))
        assertFalse(MiHomePolicy.acceptNeutralFill(white, white, true))
        assertTrue(MiHomePolicy.acceptNeutralFill(white, white, false))
        assertFalse(MiHomePolicy.acceptNeutralFill(0, white, false))
        assertFalse(MiHomePolicy.acceptNeutralFill(0, blue, true))
        assertFalse(MiHomePolicy.acceptNeutralFill(0, 0, true))
        assertFalse(MiHomePolicy.acceptNeutralFill(blue, white, true))
    }

    @Test fun nativeBlendPairSemanticsPreserveAccentAndRejectAmbiguity() {
        val modes = intArrayOf(28, 18)
        val light = intArrayOf(0xccfafafa.toInt(), 0x1a181818)
        val dark = intArrayOf(0xcc303030.toInt(), 0x1a676767)
        assertTrue(MiHomePolicy.isNeutralBlendPair(light, modes))
        assertTrue(MiHomePolicy.isNeutralBlendPair(modes, dark))
        assertFalse(MiHomePolicy.isNeutralBlendPair(modes, intArrayOf(0xff3482ff.toInt(), 0x1a181818)))
        assertFalse(MiHomePolicy.isNeutralBlendPair(modes, modes))
        assertFalse(MiHomePolicy.isNeutralBlendPair(modes, intArrayOf(0)))
        assertFalse(MiHomePolicy.isNeutralBlendPair(null, light))
    }
}
