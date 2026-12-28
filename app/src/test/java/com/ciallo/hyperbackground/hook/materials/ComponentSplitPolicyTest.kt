package com.ciallo.hyperbackground.hook.materials

import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import com.ciallo.hyperbackground.appearance.componentEnabled
import com.ciallo.hyperbackground.appearance.CardConfigCodec
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import org.junit.Assert.*
import org.junit.Test

class ComponentSplitPolicyTest {
    @Test fun componentSplitDefaultsAndRuntimeAreIndependent() {
        val s=SettingsAppearanceSettings()
        assertTrue(s.componentEnabled(ComponentKeys.BOTTOM_SHEET))
        assertFalse(s.componentEnabled(ComponentKeys.FLOATING_BAR))
        assertTrue(s.componentEnabled(ComponentKeys.FLOATING_NAV_BAR))
        val p=DynamicMaterialPalette(enabled=true,popup=false,bottomSheet=true,
            floatingBar=false,floatingNavBar=true)
        assertFalse(p.enabledFor("example.app",ComponentKeys.POPUP))
        assertTrue(p.enabledFor("example.app",ComponentKeys.BOTTOM_SHEET))
        assertFalse(p.enabledFor("example.app",ComponentKeys.FLOATING_BAR))
        assertTrue(p.enabledFor("example.app",ComponentKeys.FLOATING_NAV_BAR))
    }
    @Test fun topButtonDefaultAndExplicitDisableSurviveTransfer() {
        assertTrue(SettingsAppearanceSettings().componentTopBarButton)
        assertTrue(DynamicMaterialPalette(enabled=true).enabledFor("example.app", ComponentKeys.TOP_BAR_BUTTON))
        val off = SettingsAppearanceSettings(componentTopBarButton=false)
        assertFalse(CardConfigCodec.decode(CardConfigCodec.encode(off)).componentTopBarButton)
        assertFalse(CardConfigCodec.decode("""{"version":1,"type":"hyperbackground_card_config","card":{}}""",
            fallbackTopBarButton=false).componentTopBarButton)
    }
    @Test fun legacyPerAppScopesMigrateOnlyOnFirstSplit() {
        val old=setOf(ComponentKeys.encode(ComponentKeys.POPUP,"example.app"),
            ComponentKeys.encode(ComponentKeys.FLOATING_BAR,"example.app"))
        val migrated=ComponentKeys.migrateExclusions(old,false,false)
        assertTrue(ComponentKeys.encode(ComponentKeys.BOTTOM_SHEET,"example.app") in migrated)
        assertTrue(ComponentKeys.encode(ComponentKeys.FLOATING_NAV_BAR,"example.app") in migrated)
        assertEquals(old,ComponentKeys.migrateExclusions(old,true,true))
    }
    @Test fun cardConfigRoundTripSupportsNewScopes() {
        val source=SettingsAppearanceSettings(componentBottomSheet=false,componentFloatingBar=true,
            componentFloatingNavBar=false)
        val incoming=CardConfigCodec.decode(CardConfigCodec.encode(source))
        val result=CardConfigCodec.mergeCard(SettingsAppearanceSettings(),incoming)
        assertFalse(result.componentBottomSheet)
        assertTrue(result.componentFloatingBar)
        assertFalse(result.componentFloatingNavBar)
    }
}
