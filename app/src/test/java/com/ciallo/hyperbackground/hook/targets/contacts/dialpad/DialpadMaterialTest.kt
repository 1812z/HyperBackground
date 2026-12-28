package com.ciallo.hyperbackground.hook.targets.contacts.dialpad

import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import org.junit.Assert.assertEquals
import org.junit.Test

class DialpadMaterialTest {
    private val pkg = "com.android.contacts"
    private val day = SoftGlassParams()
    private val night = LiquidGlassParams(refractionStrength = 91)
    private val p = DynamicMaterialPalette(enabled = true, mode = CARD_BACKGROUND_SOFT_GLASS,
        darkMode = CARD_BACKGROUND_LIQUID, lightGlass = day, darkLiquidGlass = night,
        lightFrost = 0x118899aa)

    @Test fun panelOpacityAdjustsOnlyTheRecordedTint() {
        assertEquals(0x408899aa, DialpadMaterial.withPanelOpacity(0x808899aa.toInt(), 0.5f))
        assertEquals(0x008899aa, DialpadMaterial.withPanelOpacity(0x808899aa.toInt(), 0f))
        assertEquals(0x808899aa.toInt(), DialpadMaterial.withPanelOpacity(0x808899aa.toInt(), 1f))
    }

    @Test fun dayNightAndInheritanceUseEffectiveMaterial() {
        val soft = DialpadMaterial.Soft(day, 0x118899aa)
        assertEquals(soft, DialpadMaterial.resolve(p, false, pkg))
        assertEquals(DialpadMaterial.Liquid(night), DialpadMaterial.resolve(p, true, pkg))
        assertEquals(soft, DialpadMaterial.resolve(p.copy(darkFollowsLight = true), true, pkg))
    }

    @Test fun disabledScopeAndOtherMaterialsKeepIndependentBackdrop() {
        listOf(p.copy(enabled = false), p.copy(standaloneCard = false),
            p.copy(disabledPackages = setOf(pkg)),
            p.copy(disabledComponents = setOf(ComponentKeys.encode(ComponentKeys.STANDALONE_CARD, pkg))),
            p.copy(mode = CARD_BACKGROUND_COLOR), p.copy(mode = CARD_BACKGROUND_FROST)
        ).forEach { assertEquals(DialpadMaterial.Native, DialpadMaterial.resolve(it, false, pkg)) }
        assertEquals(DialpadMaterial.Native, DialpadMaterial.resolve(p.copy(darkMode = CARD_BACKGROUND_SYSTEM), true, pkg))
    }
}
