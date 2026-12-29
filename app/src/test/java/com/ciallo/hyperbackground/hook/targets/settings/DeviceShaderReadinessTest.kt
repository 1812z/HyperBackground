package com.ciallo.hyperbackground.hook.targets.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceShaderReadinessTest {
    @Test fun committedFrameBeforeEffectAttaches() {
        assertFalse(DeviceShaderReadiness.canHide(true, true, true, false, false))
        assertFalse(DeviceShaderReadiness.canHide(true, true, true, true, false))
        assertTrue(DeviceShaderReadiness.canHide(true, true, true, true, true))
    }

    @Test fun effectAttachesBeforeWallpaperCommits() {
        assertFalse(DeviceShaderReadiness.canHide(true, false, true, true, true))
        assertTrue(DeviceShaderReadiness.canHide(true, true, true, true, true))
    }

    @Test fun detachedOrReplacedWallpaperNeverOwnsNativeEffect() {
        assertTrue(DeviceShaderReadiness.canHide(true, true, true, true, true))
        assertFalse(DeviceShaderReadiness.canHide(true, true, false, true, true))
        assertFalse(DeviceShaderReadiness.canHide(false, true, true, true, true))
        assertFalse(DeviceShaderReadiness.canHide(true, true, true, false, true))
        assertFalse(DeviceShaderReadiness.canHide(true, true, true, true, false))
        assertFalse(DeviceShaderReadiness.canHide(true, false, true, true, true))
    }
}
