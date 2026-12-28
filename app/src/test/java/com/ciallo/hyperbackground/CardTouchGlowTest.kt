package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.glow.glowStrength
import com.ciallo.hyperbackground.hook.materials.glow.glowRadius
import com.ciallo.hyperbackground.hook.materials.glow.groupGlowRadius
import com.ciallo.hyperbackground.hook.materials.glow.glowOpacity
import com.ciallo.hyperbackground.hook.materials.render.customizeParams
import org.junit.Assert.*
import org.junit.Test

class CardTouchGlowTest {
    @Test fun oldConfigsDoNotOptInOrChangeColor() {
        val src = SoftGlassParams(blurRadiusDp = 57, syncHyperLight = true, touchGlow = true, blendColorArgb = -1)
        for (n in listOf(14, 17, 18)) {
            val migrated = decodeSoftGlass(src.encodeSoftGlass().split('|').take(n).joinToString("|"))
            assertFalse(migrated.touchGlow); assertNull(migrated.blendColorArgb)
            assertEquals(57, migrated.blurRadiusDp)
            assertEquals(n == 18, migrated.syncHyperLight)
        }
    }
    @Test fun tintAndInteractionPersistIndependentlyFromFollowAndFrost() {
        val light = SoftGlassParams(touchGlow = true, blendColorArgb = 0, syncHyperLight = true)
        val dark = light.copy(touchGlow = false, blendColorArgb = 0xDD234567.toInt(), syncHyperLight = false)
        val config = SettingsAppearanceSettings(lightSoftGlass = light, darkSoftGlass = dark)
        val imported = CardConfigCodec.decode(CardConfigCodec.encode(config))
        assertEquals(light, imported.lightSoftGlass); assertEquals(dark, imported.darkSoftGlass)
        for (value in listOf(light, dark, SoftGlassParams()))
            assertEquals(value, decodeSoftGlass(value.encodeSoftGlass()))
        val base = FloatArray(42) { 1f }
        assertArrayEquals(customizeParams(base, light), customizeParams(base, light.copy(touchGlow = false)), 0f)
    }
    @Test fun priorGlowConfigsKeepSwitchAndColorWithNewVisualDefaults() {
        val original = SoftGlassParams(touchGlow = true, blendColorArgb = 0,
            syncHyperLight = true, touchGlowSize = 250, touchGlowIntensity = 200)
        val old = original.encodeSoftGlass().split('|').take(20).joinToString("|")
        val migrated = decodeSoftGlass(old)
        assertEquals(original.copy(touchGlowSize = 175, touchGlowIntensity = 130), migrated)
        for (n in listOf(14, 17, 18)) {
            val earlier = decodeSoftGlass(original.encodeSoftGlass().split('|').take(n).joinToString("|"))
            assertEquals(175, earlier.touchGlowSize)
            assertEquals(130, earlier.touchGlowIntensity)
        }
    }
    @Test fun glowParametersClampAndRoundTripInPreferencesAndClipboard() {
        val light = SoftGlassParams(touchGlow = true, touchGlowSize = 5, touchGlowIntensity = 250, syncHyperLight = true)
        val dark = light.copy(touchGlowSize = 900, touchGlowIntensity = -5)
        val expectedLight = light.copy(touchGlowSize = 50, touchGlowIntensity = 200)
        val expectedDark = dark.copy(touchGlowSize = 300, touchGlowIntensity = 0)
        assertEquals(expectedLight, decodeSoftGlass(light.encodeSoftGlass()))
        assertEquals(expectedDark, decodeSoftGlass(dark.encodeSoftGlass()))
        val settings = SettingsAppearanceSettings(lightSoftGlass = light, darkSoftGlass = dark)
        val imported = CardConfigCodec.decode(CardConfigCodec.encode(settings))
        assertEquals(expectedLight, imported.lightSoftGlass)
        assertEquals(expectedDark, imported.darkSoftGlass)
        val parts = light.encodeSoftGlass().split('|').toMutableList()
        parts[20] = "invalid"; parts[21] = "999999999999999"
        assertEquals(light.copy(touchGlowSize = 175, touchGlowIntensity = 130), decodeSoftGlass(parts.joinToString("|")))
        val base = FloatArray(42) { 1f }
        assertArrayEquals(customizeParams(base, light), customizeParams(base, dark), 0f)
    }
    @Test fun diameterAndIntensityAreMonotonicAndBounded() {
        assertEquals(100f, glowRadius(500f, 80f, 1f, 100), 0f)
        assertEquals(175f, glowRadius(500f, 80f, 1f, 175), 0f)
        assertEquals(300f, glowRadius(500f, 80f, 1f, 500), 0f)
        assertEquals(50f, glowRadius(500f, 80f, 1f, -5), 0f)
        assertEquals(77, glowOpacity(77, 100))
        assertEquals(100, glowOpacity(77, 130))
        assertEquals(154, glowOpacity(77, 500))
        assertEquals(0, glowOpacity(77, 0))
        assertTrue(glowOpacity(32, 200) < glowOpacity(77, 200))
    }
    @Test fun groupGlowSpreadsAcrossRowsButNeverLightsNeighborGroup() {
        // Three 50dp rows, then a 10dp gap and a separate card. First-row
        // touch extends into the last row, but cannot nominate the next card.
        val groupRadius = groupGlowRadius(0f, 0f, 300f, 150f, 75f, 25f, 1f, 175)
        assertEquals(175f, groupRadius, 0f)
        assertTrue(groupRadius > 125f - 25f)
        assertEquals(0f, groupGlowRadius(0f, 160f, 300f, 310f, 75f, 25f, 1f, 300), 0f)
        assertEquals(0f, groupGlowRadius(0f, 0f, 300f, 150f, 75f, 155f, 1f, 175), 0f)
        // Exact shared boundaries nominate only one group.
        assertEquals(0f, groupGlowRadius(0f, 0f, 300f, 150f, 75f, 150f, 1f, 175), 0f)
        assertTrue(groupGlowRadius(0f, 150f, 300f, 300f, 75f, 150f, 1f, 175) > 0f)
    }
    @Test fun shortTapsFadeFromTheirActualStrengthAndStop() {
        val partial = glowStrength(100L, -1L, 0f, 110L)
        assertTrue(partial > 0f && partial < 1f)
        assertEquals(partial, glowStrength(100L, 110L, partial, 110L), 0f)
        assertTrue(glowStrength(100L, 110L, partial, 150L) < partial)
        assertEquals(0f, glowStrength(100L, 110L, partial, 260L), 0f)
        assertEquals(1f, glowStrength(100L, -1L, 0f, 1000L), 0f)
    }
}
