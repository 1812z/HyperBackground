package com.ciallo.hyperbackground.hook.materials.bar

import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import org.junit.Assert.*
import org.junit.Test

class FloatingNavPolicyTest {
    @Test fun navigationOwnershipSurvivesSubclassAndMissingCapsule() {
        assertEquals(1,FloatingNavPolicy.kind(sequenceOf("host.CustomNavigator",FloatingNavPolicy.STANDARD)))
        assertEquals(2,FloatingNavPolicy.kind(sequenceOf("host.Obfuscated",FloatingNavPolicy.LEGACY)))
        assertEquals(0,FloatingNavPolicy.kind(sequenceOf("host.CoolTabCard","android.widget.FrameLayout")))
    }
    @Test fun rejectPartialOrMalformedLensViewport() {
        assertTrue(FloatingNavPolicy.covers(-3f,-4f,101f,42f,100,40))
        assertFalse(FloatingNavPolicy.covers(0f,0f,100f,20f,100,40))
        assertFalse(FloatingNavPolicy.covers(0f,Float.NaN,100f,40f,100,40))
        assertFalse(FloatingNavPolicy.covers(0f,0f,0f,40f,0,40))
    }
    @Test fun navScopeOffIndependentOfStandaloneAndGroupMaterials() {
        val p=DynamicMaterialPalette(enabled=true, floatingNavBar=false,groupCard=true,standaloneCard=true)
        assertFalse(p.enabledFor("host",ComponentKeys.FLOATING_NAV_BAR))
        assertTrue(p.enabledFor("host",ComponentKeys.GROUP_CARD))
        assertTrue(p.enabledFor("host",ComponentKeys.STANDALONE_CARD))
        val perApp=p.copy(floatingNavBar=true,disabledComponents=setOf(ComponentKeys.encode(ComponentKeys.FLOATING_NAV_BAR,"host")))
        assertFalse(perApp.enabledFor("host",ComponentKeys.FLOATING_NAV_BAR))
        assertTrue(perApp.enabledFor("other",ComponentKeys.FLOATING_NAV_BAR))
    }
}
