package com.ciallo.hyperbackground.hook.materials.render

import com.ciallo.hyperbackground.appearance.SoftGlassParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class BionicsGlassMaterialTest {
    @Test fun shaderBaselineHasExactlyFortyTwoIndependentSlots() {
        val first = BionicsGlassMaterial.baseParams()
        val second = BionicsGlassMaterial.baseParams()
        assertEquals(42, first.size)
        assertNotSame(first, second)
        first[0] = 99f
        assertEquals(0f, second[0], 0f)
        assertEquals(42, customizeParams(second, SoftGlassParams()).size)
    }

    @Test fun tintRetainsRgbAndClampsAlpha() {
        val color = 0x80AA5500.toInt()
        val result = BionicsGlassMaterial.materialTintColor(color, SoftGlassParams(transparency = 0.0))
        assertEquals(color, result)
        val transparent = BionicsGlassMaterial.materialTintColor(color, SoftGlassParams(transparency = -100.0))
        assertEquals(0x00AA5500, transparent)
    }
}