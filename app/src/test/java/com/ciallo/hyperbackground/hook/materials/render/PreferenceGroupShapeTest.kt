package com.ciallo.hyperbackground.hook.materials.render

import org.junit.Assert.*
import org.junit.Test

class PreferenceGroupShapeTest {
    @Test fun startAndEndAreIndependentAndInteriorDoesNotGainCorners() {
        assertTrue(preferenceGroupTop(1))
        assertFalse(preferenceGroupBottom(1))
        assertFalse(preferenceGroupTop(2))
        assertFalse(preferenceGroupBottom(2))
        assertFalse(preferenceGroupTop(4))
        assertTrue(preferenceGroupBottom(4))
        assertTrue(preferenceGroupTop(5))
        assertTrue(preferenceGroupBottom(5))
        assertTrue(validPreferenceGroupFlags(7))
        assertFalse(validPreferenceGroupFlags(8))
        assertFalse(validPreferenceGroupFlags(-1))
    }

    @Test fun frameUsesCopiedVerticalBoundsAndRejectsUnrelatedAndInvalidGroups() {
        assertTrue(sameGroupVerticalBounds(20f, 90f, 20f, 90f))
        assertTrue(sameGroupVerticalBounds(20f, 90f, 20.0001f, 90.0001f))
        assertFalse(sameGroupVerticalBounds(20f, 90f, 20f, 120f))
        assertFalse(sameGroupVerticalBounds(80f, 90f, 20f, 90f))
        assertFalse(sameGroupVerticalBounds(0f, 0f, 0f, 0f))
        assertFalse(sameGroupVerticalBounds(Float.NaN, 90f, 20f, 90f))
    }
}