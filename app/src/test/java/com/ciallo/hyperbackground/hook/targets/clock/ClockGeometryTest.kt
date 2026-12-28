package com.ciallo.hyperbackground.hook.targets.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class ClockGeometryTest {
    @Test fun outlineTracksExpansionAndCollapse() {
        assertEquals(18f, ClockGeometry.radius(18f,300,60),0f)
        assertEquals(36f, ClockGeometry.radius(36f,300,700),0f)
        assertEquals(15f, ClockGeometry.radius(36f,300,30),0f)
    }
    @Test fun transientZeroSizeOrInvalidRadiusDoesNotClipOutside() {
        assertEquals(0f,ClockGeometry.radius(12f,0,60),0f)
        assertEquals(0f,ClockGeometry.radius(Float.NaN,300,60),0f)
        assertEquals(0f,ClockGeometry.radius(-4f,300,60),0f)
    }
}
