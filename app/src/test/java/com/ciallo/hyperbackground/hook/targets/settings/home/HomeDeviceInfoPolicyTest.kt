package com.ciallo.hyperbackground.hook.targets.settings.home

import org.junit.Assert.*
import org.junit.Test

class HomeDeviceInfoPolicyTest {
    @Test fun showsOnlyHyperOsVersionNotRomRegion() {
        assertEquals("OS4.0.5.0", HomeDeviceInfoPolicy.shortVersion("OS4.0.5.0.XOBCNXM"))
        assertEquals("OS4.0.5.0", HomeDeviceInfoPolicy.shortVersion("OS4.0.5.0"))
        assertEquals("AP3A.241105.008", HomeDeviceInfoPolicy.shortVersion("AP3A.241105.008"))
    }

    @Test fun displaysReportedRetailRamWithoutGuessingUnknownSkus() {
        val locale = java.util.Locale.US
        assertEquals("16 GB", HomeDeviceInfoPolicy.ramLabel(16_000_000_000L, 15_847_624_704L, locale))
        assertEquals("12 GB", HomeDeviceInfoPolicy.ramLabel(12L shl 30, 0L, locale))
        assertEquals("14.8 GiB", HomeDeviceInfoPolicy.ramLabel(0L, 15_847_624_704L, locale))
        assertEquals("\u2014", HomeDeviceInfoPolicy.ramLabel(0L, 0L, locale))
    }

    @Test fun rowMatchesNormalAndAccessibleSizes() {
        assertFalse(HomeDeviceInfoPolicy.stackChips(360f, 1f))
        assertFalse(HomeDeviceInfoPolicy.stackChips(360f, 1.3f))
        assertTrue(HomeDeviceInfoPolicy.stackChips(250f, 1f))
        assertTrue(HomeDeviceInfoPolicy.stackChips(360f, 2f))
        assertFalse(HomeDeviceInfoPolicy.stackChips(0f, 2f))
    }

    @Test fun decodeIsBoundedForPhoneTabletAndPanorama() {
        for ((w, h) in listOf(1080 to 2400, 512 to 256, 12000 to 64, Int.MAX_VALUE to 1)) {
            val n = HomeDeviceInfoPolicy.sampleSize(w, h)
            assertTrue(maxOf(w, h) / n <= 512)
            assertEquals(0, n and (n - 1))
            if (n > 1) assertTrue(maxOf(w,h) / (n / 2) > 512)
        }
    }
}
