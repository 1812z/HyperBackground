package com.ciallo.hyperbackground.hook.materials.topbar

import org.junit.Assert.assertEquals
import org.junit.Test

class TopBarScrollTest {
    @Test fun forwardedScrollDoesNotEraseNativeMask() {
        assertEquals(0f, measuredTopBlur(0, 0, 2f, atTop = true))
        assertEquals(null, measuredTopBlur(0, 0, 2f))
        assertEquals(null, measuredTopBlur(null, -1, 2f))
        assertEquals(.5f, measuredTopBlur(0, 48, 2f))
        assertEquals(.25f, measuredTopBlur(24, 0, 2f))
    }

    @Test fun viewportMovesBeforeListOffsetChanges() {
        assertEquals(0f, headerBlurProgress(-10, 0f, 2f))
        assertEquals(0f, headerBlurProgress(-12, 0f, 2.75f))
        assertEquals(.03125f, headerBlurProgress(-5, 0f, 2f))
        assertEquals(.5f, headerBlurProgress(40, 0f, 2f))
        assertEquals(1f, headerBlurProgress(160, .01f, 2f))
        assertEquals(.75f, headerBlurProgress(10, .75f, 2f))
        assertEquals(null, headerBlurProgress(-8, null, 2f))
    }

    @Test fun followsDistanceInBothDirections() {
        val offsets = listOf(-4, 0, 24, 48, 96, 240, 72, 0)
        assertEquals(listOf(0f, 0f, .25f, .5f, 1f, 1f, .75f, 0f),
            offsets.map { topBlurFraction(it, 2f) })
        assertEquals(.5f, topBlurFraction(72, 3f), 0f)
    }
}
