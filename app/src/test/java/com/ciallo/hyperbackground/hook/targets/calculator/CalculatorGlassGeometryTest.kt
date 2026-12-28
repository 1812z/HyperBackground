package com.ciallo.hyperbackground.hook.targets.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorGlassGeometryTest {
    @Test fun exactCircleAvoidsDegenerateBionicsBranchOnly() {
        assertTrue(CalculatorGlassGeometry.needsCircleGuard(156, 156, 78f))
        assertEquals(77f, CalculatorGlassGeometry.radius(156, 156, 78f), 0f)
        assertEquals(77f, CalculatorGlassGeometry.radius(156, 156, 1800f), 0f)
        assertFalse(CalculatorGlassGeometry.needsCircleGuard(157, 156, 78f))
        assertEquals(78f, CalculatorGlassGeometry.radius(157, 156, 78f), 0f)
    }

    @Test fun nonMaximalAndOtherBoundsRetainNativeGeometry() {
        assertFalse(CalculatorGlassGeometry.needsCircleGuard(156, 156, 70f))
        assertEquals(70f, CalculatorGlassGeometry.radius(156, 156, 70f), 0f)
        assertEquals(60f, CalculatorGlassGeometry.radius(120, 144, 1800f), 0f)
        assertEquals(0f, CalculatorGlassGeometry.radius(0, 0, 78f), 0f)
        assertEquals(0f, CalculatorGlassGeometry.radius(1, 1, 78f), 0f)
    }
}
