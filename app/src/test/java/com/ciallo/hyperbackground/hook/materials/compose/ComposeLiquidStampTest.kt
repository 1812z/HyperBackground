package com.ciallo.hyperbackground.hook.materials.compose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeLiquidStampTest {
    @Test fun scrollUpdatesOnlyChangedPositionWithoutRecomposition() {
        val state = ComposeLiquidStamp()
        fun changed(y: Int) = state.changed(3, y, 200, 60, 1080, 2400, 7, true)
        assertTrue(changed(20))
        state.mark(3, 20, 200, 60, 1080, 2400, 7, true)
        repeat(60) { assertFalse(changed(20)) }
        assertTrue(changed(-10))
        state.mark(3, -10, 200, 60, 1080, 2400, 7, true)
        assertFalse(changed(-10))
    }

    @Test fun sourceReplacementHostResizeAndDisableRefreshEvenAtSamePosition() {
        val state = ComposeLiquidStamp()
        state.mark(0, 0, 100, 100, 720, 1280, 1, true)
        assertTrue(state.changed(0, 0, 100, 100, 720, 1280, 2, true))
        assertTrue(state.changed(0, 0, 100, 100, 720, 900, 1, true))
        assertTrue(state.changed(0, 0, 100, 100, 720, 1280, 1, false))
        assertTrue(state.changed(0, 0, 88, 100, 720, 1280, 1, true))
    }
}
