package com.ciallo.hyperbackground.appearance

import org.junit.Assert.*
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import org.junit.Test

class CardCornerSettingsTest {
    private val custom = CardCornerSettings(enabled = true, radiusDp = 40)

    @Test fun offAndUnknownDoNotOverrideNativePaths() {
        assertEquals(-1f, CardCornerSettings().resolvePx(3f, 300f, 300f, true), 0f)
        assertEquals(-1f, custom.resolvePx(3f, 300f, 300f, false), 0f)
        assertEquals(-1f, custom.resolvePx(3f, 300f, 0f, true), 0f)
        assertEquals(-1f, custom.resolvePx(Float.NaN, 300f, 300f, true), 0f)
    }

    @Test fun squareIsNotTheDefaultSentinel() {
        assertEquals(0f, custom.copy(radiusDp = 0).resolvePx(3f, 300f, 300f, true), 0f)
    }

    @Test fun preferDpButNeverOverlapTheEnds() {
        assertEquals(80f, custom.resolvePx(2f, 400f, 400f, true), 0f)
        assertEquals(20f, custom.resolvePx(3f, 400f, 40f, true), 0f)
        assertEquals(14f, custom.resolvePx(3f, 28f, 400f, true), 0f)
    }

    @Test fun keepOnlyExistingGroupEnds() {
        assertEquals(40f, custom.resolvePx(3f, 400f, 40f, true, true, false), 0f)
        assertEquals(40f, custom.resolvePx(3f, 400f, 40f, true, false, true), 0f)
        assertEquals(0f, custom.resolvePx(3f, 400f, 40f, true, false, false), 0f)
    }

    @Test fun inputLimitsAndInactiveValueSurviveRoundTrip() {
        assertEquals(0, CardCornerSettings(radiusDp = -5).normalized().radiusDp)
        assertEquals(CardCornerSettings(false, 40), CardCornerSettings(false, 91).normalized())
        assertEquals(40f, custom.copy(radiusDp = 1000).resolvePx(1f, 200f, 200f, true), 0f)
    }
    @Test fun oldCardJsonAndResetReturnToHostGeometry() {
        val old = CardConfigCodec.decode("""{"version":1,"type":"hyperbackground_card_config","card":{"backgroundMode":2,"customEnabled":true}}""")
        assertEquals(CardCornerSettings(), old.cardCorners)
        val target = SettingsAppearanceSettings(homeOpacity = 47, preserveCardAccent = false)
        val imported = CardConfigCodec.decode(CardConfigCodec.encode(old.copy(cardCorners = custom.copy(radiusDp = 0))))
        val merged = CardConfigCodec.mergeCard(target, imported)
        assertEquals(CardCornerSettings(true, 0), merged.cardCorners)
        assertEquals(47, merged.homeOpacity)
        assertFalse(merged.preserveCardAccent)
        val reset = CardConfigCodec.reset(merged)
        assertEquals(CardCornerSettings(), reset.cardCorners)
        assertEquals(47, reset.homeOpacity)
    }

    @Test fun cornerUpdatesDoNotChangeMaterialModeScopeOrDarkPalette() {
        val base = DynamicMaterialPalette(enabled = true, mode = CARD_BACKGROUND_SOFT_GLASS,
            darkMode = CARD_BACKGROUND_LIQUID, disabledPackages = setOf("excluded"))
        val active = base.copy(cardCorners = custom)
        assertNotEquals(base, active)
        assertEquals(custom, active.forNight(false).cardCorners)
        assertEquals(custom, active.forNight(true).cardCorners)
        assertEquals(CARD_BACKGROUND_LIQUID, active.forNight(true).mode)
        assertFalse(active.anyEnabledFor("excluded"))
        assertEquals(-1f, active.copy(cardCorners = custom.copy(enabled = false))
            .cardCorners.resolvePx(2f, 100f, 100f, true), 0f)
    }
}
