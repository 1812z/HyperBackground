package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.render.customizeParams
import org.junit.Assert.*
import org.junit.Test

class SoftGlassTest {
    private val glass = SoftGlassParams(shapeEdgeWidth = 10.0, shapeEdgePower = -20.0, reflectionLighten = -15.0)

    @Test fun preferencesAndClipboardRoundTrip() {
        assertEquals(glass, decodeSoftGlass(glass.encodeSoftGlass()))
        val old = glass.encodeSoftGlass().split('|').take(14).joinToString("|")
        assertEquals(SoftGlassParams(), decodeSoftGlass(old))
        val settings = SettingsAppearanceSettings(lightSoftGlass = glass, darkSoftGlass = glass.copy(highlight = false))
        val decoded = CardConfigCodec.decode(CardConfigCodec.encode(settings))
        assertEquals(settings.lightSoftGlass, decoded.lightSoftGlass)
        assertEquals(settings.darkSoftGlass, decoded.darkSoftGlass)
    }

    @Test fun signedEdgeLightAndShape() {
        val source = FloatArray(42) { 1f }
        val params = customizeParams(source, glass)
        assertEquals(1.1f, params[19], .0001f)
        assertEquals(.8f, params[20], .0001f)
        assertEquals(-.5f, params[23], .0001f)
        assertEquals(1f, source[23], .0001f)
    }

    @Test fun widerShapeEdgesPersistAndRenderWithoutChangingOtherRanges() {
        val widthMax = SoftGlassParams.SHAPE_EDGE_WIDTH_MAX
        assertEquals(100.0, widthMax, 0.0)
        val expanded = SoftGlassParams(shapeEdgeWidth = 98.5, shapeEdgePower = 68.0)
        val expected = expanded.copy(shapeEdgePower = 50.0)
        assertEquals(expected, decodeSoftGlass(expanded.encodeSoftGlass()))
        val settings = SettingsAppearanceSettings(lightSoftGlass = expanded, darkSoftGlass = expanded.copy(shapeEdgeWidth = 900.0))
        val imported = CardConfigCodec.decode(CardConfigCodec.encode(settings))
        assertEquals(expected, imported.lightSoftGlass)
        assertEquals(widthMax, imported.darkSoftGlass.shapeEdgeWidth, 0.0)
        val baseline = FloatArray(42).apply { this[19] = 72f }
        assertEquals(36f, customizeParams(baseline, SoftGlassParams(shapeEdgeWidth = -50.0))[19], 0f)
        assertEquals(72f, customizeParams(baseline, SoftGlassParams())[19], 0f)
        assertEquals(108f, customizeParams(baseline, SoftGlassParams(shapeEdgeWidth = 50.0))[19], 0f)
        assertEquals(144f, customizeParams(baseline, imported.darkSoftGlass)[19], 0f)
        assertEquals(144f, customizeParams(baseline, SoftGlassParams(shapeEdgeWidth = 1000.0))[19], 0f)
        assertEquals(72f, customizeParams(baseline, SoftGlassParams(shapeEdgeWidth = Double.NaN))[19], 0f)
    }
}
