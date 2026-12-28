package com.ciallo.hyperbackground.hook.materials.card

import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import org.junit.Assert.*
import org.junit.Test

class CardAccentPolicyTest {
    @Test fun scopeIsOptOutAndSurvivesNightResolution() {
        assertTrue(SettingsAppearanceSettings().preserveCardAccent)
        assertTrue(DynamicMaterialPalette().preserveCardAccent)
        assertFalse(DynamicMaterialPalette(preserveCardAccent = false).forNight(true).preserveCardAccent)
    }

    @Test fun semanticAccentIsTranslucentAndKeepsOriginalHue() {
        val native = 0xff008877.toInt()
        assertTrue(CardAccentPolicy.matches(native, native, null))
        assertEquals(0x64008877, CardAccentPolicy.tint(native))
        assertEquals(0x32008877, CardAccentPolicy.tint(0x80008877.toInt()))
        assertEquals(0, CardAccentPolicy.alpha(0x008877))
        assertEquals(184, CardAccentPolicy.connectedAlpha(native, night = false))
        assertEquals(140, CardAccentPolicy.connectedAlpha(native, night = true))
        assertEquals(0, CardAccentPolicy.connectedAlpha(0x008877, night = false))
    }

    @Test fun originalAnimatorOpacityComposesWithTranslucentInkWithoutDoubleAlpha() {
        val accent = 0xff0073dd.toInt()
        assertEquals(0x000073dd, CardAccentPolicy.connectedTint(accent, 0, false))
        assertEquals(0x5c0073dd, CardAccentPolicy.connectedTint(accent, 128, false))
        assertEquals(0xb80073dd.toInt(), CardAccentPolicy.connectedTint(accent, 255, false))
        assertEquals(0x8c0073dd.toInt(), CardAccentPolicy.connectedTint(accent, 255, true))
    }

    @Test fun neutralWarningErrorAndUnrelatedSaturatedFillsAreNotAccents() {
        val accent = 0xff0478bb.toInt()
        val warning = 0xffe28b00.toInt()
        assertFalse(CardAccentPolicy.matches(warning, accent, null))
        assertFalse(CardAccentPolicy.matches(accent, accent, accent))
        assertFalse(CardAccentPolicy.matches(-1, -1, null))
        assertFalse(CardAccentPolicy.matches(0x100478bb, accent, null))
    }
}
