package com.ciallo.hyperbackground.hook.materials.bar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomGradientPolicyTest {
    @Test fun disabledAndUnavailableLeaveHostPainterIntact() {
        assertFalse(BottomGradientPolicy.hideNative(false, false, true))
        assertFalse(BottomGradientPolicy.hideNative(false, true, false))
    }

    @Test fun clearWithoutBlurApiAndSuccessfulGradientCanSuppressThePainter() {
        assertTrue(BottomGradientPolicy.hideNative(true, true, false))
        assertTrue(BottomGradientPolicy.hideNative(true, false, false))
        assertTrue(BottomGradientPolicy.hideNative(false, true, true))
    }
}
