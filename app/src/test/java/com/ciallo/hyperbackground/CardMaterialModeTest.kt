package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import org.junit.Assert.*
import org.junit.Test

class CardMaterialModeTest {
    @Test fun legacySharedModeMigratesWithoutAlteringDarkOnLightEdit() {
        val old = SettingsAppearanceSettings(customCardEnabled = true, cardBackgroundMode = CARD_BACKGROUND_SOFT_GLASS)
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, old.cardMaterialType(true))
        val edited = old.withCardMaterialType(false, CARD_BACKGROUND_SYSTEM)
        assertEquals(CARD_BACKGROUND_SYSTEM, edited.cardMaterialType(false))
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, edited.cardMaterialType(true))
        val follows = edited.copy(cardDarkFollowsLight = true)
        assertEquals(CARD_BACKGROUND_SYSTEM, follows.cardMaterialType(true))
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, follows.copy(cardDarkFollowsLight = false).cardMaterialType(true))
    }

    @Test fun darkOnlyKeepsDomainInstalledButLightViewUsesSystem() {
        val raw = DynamicMaterialPalette(enabled = false, darkMode = CARD_BACKGROUND_SOFT_GLASS)
        assertFalse(raw.forNight(false).enabled)
        assertTrue(raw.forNight(true).enabled)
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, raw.forNight(true).mode)
        assertTrue(raw.anyEnabledFor("com.android.settings"))
        assertTrue(raw.anyEnabledFor("com.android.settings", ComponentKeys.GROUP_CARD))
        assertFalse(raw.copy(disabledPackages = setOf("com.android.settings")).anyEnabledFor("com.android.settings"))
        assertFalse(raw.copy(darkFollowsLight = true).anyEnabledFor("com.android.settings"))
        assertFalse(raw.copy(groupCard = false).anyEnabledFor("com.android.settings", ComponentKeys.GROUP_CARD))
    }

    @Test fun exportsAndImportsIndependentAndHiddenType() {
        val config = SettingsAppearanceSettings()
            .withCardMaterialType(false, CARD_BACKGROUND_FROST)
            .withCardMaterialType(true, CARD_BACKGROUND_SOFT_GLASS)
            .copy(cardDarkFollowsLight = true)
        val decoded = CardConfigCodec.decode(CardConfigCodec.encode(config))
        assertEquals(CARD_BACKGROUND_FROST, decoded.cardMaterialType(true))
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, decoded.copy(cardDarkFollowsLight = false).cardMaterialType(true))
        val merged = CardConfigCodec.mergeCard(SettingsAppearanceSettings(homeOpacity = 34), decoded)
        assertEquals(34, merged.homeOpacity)
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, merged.darkCardBackgroundMode)
        assertNull(CardConfigCodec.reset(merged).darkCardBackgroundMode)
    }
}
