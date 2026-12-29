package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.liquid.PressLens
import com.ciallo.hyperbackground.hook.materials.liquid.BackdropRecording
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.targets.contacts.dialpad.DialpadMaterial
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class LiquidMaterialTest {
    @Test fun settingsRoundTripAndResetDoNotChangeOldModes() {
        val old = CardConfigCodec.decode("""{"version":1,"type":"hyperbackground_card_config","card":{"backgroundMode":2,"customEnabled":true}}""")
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, old.cardMaterialType(false))
        assertEquals(LiquidGlassParams(), old.darkLiquidGlass)
        val dark = LiquidGlassParams(false, 72, 24)
        val changed = old.withCardMaterialType(true, CARD_BACKGROUND_LIQUID)
            .copy(darkLiquidGlass = dark)
        val imported = CardConfigCodec.decode(CardConfigCodec.encode(changed))
        assertEquals(CARD_BACKGROUND_LIQUID, imported.cardMaterialType(true))
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, imported.cardMaterialType(false))
        assertEquals(dark, imported.darkLiquidGlass)
        assertEquals(CARD_BACKGROUND_SOFT_GLASS, imported.copy(cardDarkFollowsLight = true).cardMaterialType(true))
        val reset = CardConfigCodec.reset(imported.copy(homeOpacity = 47))
        assertEquals(47, reset.homeOpacity)
        assertEquals(LiquidGlassParams(), reset.darkLiquidGlass)
        assertEquals(CARD_BACKGROUND_SYSTEM, reset.cardMaterialType(false))
    }
    @Test fun onlyDarkLiquidStillInstallsDomainAndHonorsScope() {
        val p = DynamicMaterialPalette(enabled = false, darkMode = CARD_BACKGROUND_LIQUID)
        assertTrue(p.anyEnabledFor("com.android.settings"))
        assertFalse(p.forNight(false).enabled)
        assertEquals(CARD_BACKGROUND_LIQUID, p.forNight(true).mode)
        assertFalse(p.copy(disabledPackages = setOf("com.android.settings")).anyEnabledFor("com.android.settings"))
    }
    @Test fun invalidParamsAreBoundedAndMissingSettingsEnableTouch() {
        assertEquals(LiquidGlassParams(true, 55, 12), LiquidGlassParams.decode(null))
        assertEquals(LiquidGlassParams(false, 100, 1), LiquidGlassParams.decode("false,300,-5"))
        assertEquals(LiquidGlassParams(true, 55, 40), LiquidGlassParams.decode("?,n/a,40"))
    }
    @Test fun tintAndTouchControlsRoundTripWithoutChangingOldThreeFields() {
        val previous = LiquidGlassParams.decode("false,55,12")
        assertEquals(0x00FFFFFF, previous.baseColorArgb)
        assertEquals(100, previous.touchStrength)
        assertEquals(72, previous.touchRangeDp)
        assertFalse(previous.touchEnabled)
        val customized = LiquidGlassParams(true, 80, 38, 0xDDAABBCC.toInt(), 156, 132)
        assertEquals(customized, LiquidGlassParams.decode(customized.encode()))
        val cfg = SettingsAppearanceSettings().withCardMaterialType(false, CARD_BACKGROUND_LIQUID)
            .copy(lightLiquidGlass = customized)
        assertEquals(customized, CardConfigCodec.decode(CardConfigCodec.encode(cfg)).lightLiquidGlass)
        assertEquals(LiquidGlassParams(), CardConfigCodec.reset(cfg).lightLiquidGlass)
        assertFalse(customized.copy(touchStrength = 0).touchEnabled)
        assertTrue(customized.copy(refractionStrength = 0).touchEnabled)
        assertEquals(40, customized.copy(edgeWidthDp = 100).normalized().edgeWidthDp)
        assertEquals(200, customized.copy(touchStrength = 500).normalized().touchStrength)
        assertEquals(32, customized.copy(touchRangeDp = 2).normalized().touchRangeDp)
        assertEquals(144, customized.copy(touchRangeDp = 190).normalized().touchRangeDp)
        assertEquals(0x00112233, customized.copy(baseColorArgb = 0x00112233).normalized().baseColorArgb)
    }
    @Test fun edgeOpticsMigrateAndRoundTripIndependently() {
        val previous = LiquidGlassParams.decode("true,55,12,16777215,100,72")
        assertEquals(75, previous.edgeConcentration)
        assertFalse(previous.edgeHighlight)
        val original = LiquidGlassParams.decode("true,55,12")
        assertEquals(previous, original)
        val configured = previous.copy(edgeConcentration = 100, edgeHighlight = true)
        assertEquals(configured, LiquidGlassParams.decode(configured.encode()))
        val settings = SettingsAppearanceSettings().withCardMaterialType(true, CARD_BACKGROUND_LIQUID)
            .copy(darkLiquidGlass = configured)
        val decoded = CardConfigCodec.decode(CardConfigCodec.encode(settings))
        assertEquals(configured, decoded.darkLiquidGlass)
        assertEquals(LiquidGlassParams(), decoded.lightLiquidGlass)
        assertEquals(LiquidGlassParams(), CardConfigCodec.reset(decoded).darkLiquidGlass)
        assertEquals(0, configured.copy(edgeConcentration = -10).normalized().edgeConcentration)
        assertEquals(100, configured.copy(edgeConcentration = 125).normalized().edgeConcentration)
        assertEquals(75, LiquidGlassParams.decode("true,55,12,16777215,100,72,nope,nope").edgeConcentration)
    }
    @Test fun blurMigratesClampsAndWorksWithoutTouchOrRefraction() {
        val legacy = LiquidGlassParams.decode("false,0,12,16777215,100,72,75,true")
        assertEquals(0, legacy.blurRadiusDp)
        assertFalse(legacy.needsBackdrop)
        val strong = legacy.copy(blurRadiusDp = 24)
        assertTrue(strong.needsBackdrop)
        assertEquals(strong, LiquidGlassParams.decode(strong.encode()))
        assertEquals(24, strong.copy(blurRadiusDp = 100).normalized().blurRadiusDp)
        assertEquals(0, strong.copy(blurRadiusDp = -1).normalized().blurRadiusDp)
        val cfg = SettingsAppearanceSettings().copy(lightLiquidGlass = strong, darkLiquidGlass = legacy)
        val restored = CardConfigCodec.decode(CardConfigCodec.encode(cfg))
        assertEquals(strong, restored.lightLiquidGlass)
        assertEquals(0, restored.darkLiquidGlass.blurRadiusDp)
        assertEquals(0, CardConfigCodec.reset(restored).lightLiquidGlass.blurRadiusDp)
    }
    @Test fun highlightControlsKeepLegacyLookAndAreIndependentOfBackdrop() {
        val legacy = LiquidGlassParams.decode("false,0,12,16777215,100,72,75,true,0")
        assertTrue(legacy.highlightEnabled)
        assertFalse(legacy.needsBackdrop)
        assertEquals(.95f, legacy.highlightWidthDp, 0f)
        assertEquals(100, legacy.highlightStrength)
        val changed = legacy.copy(highlightStrength = 170, highlightWidth = 240)
        assertEquals(.95f * 2.4f, changed.highlightWidthDp, .00001f)
        assertEquals(changed, LiquidGlassParams.decode(changed.encode()))
        assertFalse(changed.copy(edgeHighlight = false).highlightEnabled)
        assertFalse(changed.copy(highlightStrength = 0).highlightEnabled)
        assertEquals(200, changed.copy(highlightStrength = 300).normalized().highlightStrength)
        assertEquals(400, changed.copy(highlightWidth = 999).normalized().highlightWidth)
        assertEquals(20, changed.copy(highlightWidth = -1).normalized().highlightWidth)
        val config = SettingsAppearanceSettings().copy(lightLiquidGlass = legacy, darkLiquidGlass = changed)
        val restored = CardConfigCodec.decode(CardConfigCodec.encode(config))
        assertEquals(legacy, restored.lightLiquidGlass)
        assertEquals(changed, restored.darkLiquidGlass)
        assertEquals(LiquidGlassParams(), CardConfigCodec.reset(restored).darkLiquidGlass)
    }
    @Test fun dispersionDefaultsToOffAndPreservesLegacyOpticsAndPresets() {
        val oldRecord = "false,80,17,16777215,91,72,49,true,5,160,200"
        val old = LiquidGlassParams.decode(oldRecord)
        assertEquals(0, LiquidGlassParams().dispersionStrength)
        assertEquals(0, old.dispersionStrength)
        assertEquals(oldRecord, old.encode())
        val changed = old.copy(dispersionStrength = 73)
        assertEquals(changed, LiquidGlassParams.decode(changed.encode()))
        assertEquals(0, LiquidGlassParams.decode("$oldRecord,invalid").dispersionStrength)
        assertEquals(0, changed.copy(dispersionStrength = -1).normalized().dispersionStrength)
        assertEquals(100, changed.copy(dispersionStrength = 300).normalized().dispersionStrength)
        // Dispersion is part of refraction, rather than an independent sampling layer.
        assertFalse(changed.copy(refractionStrength = 0, blurRadiusDp = 0).needsBackdrop)
        val settings = SettingsAppearanceSettings().copy(lightLiquidGlass = changed,
            darkLiquidGlass = old.copy(dispersionStrength = 29))
        val restored = CardConfigCodec.decode(CardConfigCodec.encode(settings))
        assertEquals(settings.lightLiquidGlass, restored.lightLiquidGlass)
        assertEquals(settings.darkLiquidGlass, restored.darkLiquidGlass)
        assertEquals(0, CardConfigCodec.reset(restored).lightLiquidGlass.dispersionStrength)
        assertEquals(0, CardConfigCodec.reset(restored).darkLiquidGlass.dispersionStrength)
    }

    @Test fun dispersionTracksRuntimePreferenceChangesAndDarkInheritanceWithoutOverridingScope() {
        val pkg = "com.android.contacts"
        val light = LiquidGlassParams(dispersionStrength = 27)
        val dark = LiquidGlassParams(dispersionStrength = 68)
        val values = mutableMapOf<String, Any>(
            KEY_CUSTOM_CARD_ENABLED to true,
            KEY_CARD_BACKGROUND_MODE to CARD_BACKGROUND_LIQUID,
            KEY_DARK_CARD_BACKGROUND_MODE to CARD_BACKGROUND_LIQUID,
            KEY_LIGHT_LIQUID to light.encode(),
            KEY_DARK_LIQUID to dark.encode(),
        )
        val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) {
            _, method, _ -> if (method.name == "getAll") values.toMap() else error(method.name)
        } as SharedPreferences
        fun resolve(night: Boolean) = DialpadMaterial.resolve(DynamicMaterialPalette.read(prefs), night, pkg)
        assertEquals(DialpadMaterial.Liquid(light), resolve(false))
        assertEquals(DialpadMaterial.Liquid(dark), resolve(true))
        values[KEY_CARD_DARK_FOLLOWS_LIGHT] = true
        assertEquals(DialpadMaterial.Liquid(light), resolve(true))
        val adjusted = light.copy(dispersionStrength = 42)
        values[KEY_LIGHT_LIQUID] = adjusted.encode()
        assertEquals(DialpadMaterial.Liquid(adjusted), resolve(true))
        values[KEY_APP_COMPONENT_DISABLED] = setOf(ComponentKeys.encode(ComponentKeys.STANDALONE_CARD, pkg))
        assertEquals(DialpadMaterial.Native, resolve(false))
        values.remove(KEY_APP_COMPONENT_DISABLED)
        values[KEY_APP_SCOPE_DISABLED] = setOf(pkg)
        assertEquals(DialpadMaterial.Native, resolve(true))
    }

    @Test fun recordTracksRealDisplayListRatherThanLastObservedParentMotion() {
        val stamp = BackdropRecording()
        val original = floatArrayOf(0f,0f,192f,0f,192f,192f,0f,192f,0f,0f,192f,192f)
        assertFalse(stamp.hasRecording)
        stamp.mark(original)
        assertFalse(stamp.changed(original))
        // An observer must compare to the displayed state: otherwise many tiny parent
        // translations accumulate forever without ever crossing the per-check threshold.
        val smallStep = original.copyOf().apply { for (i in 1 until size step 2) this[i] += .05f }
        assertFalse(stamp.changed(smallStep))
        val moved = original.copyOf().apply { for (i in 1 until size step 2) this[i] += .15f }
        assertTrue(stamp.changed(moved))
        assertTrue(stamp.changed(moved)) // observing does not change recording
        stamp.mark(moved)
        assertFalse(stamp.changed(moved))
        val reScaled = moved.copyOf().apply { this[2] *= 1.02f }
        assertTrue(stamp.changed(reScaled))
        val clipped = moved.copyOf().apply { this[11] -= .5f }
        assertTrue(stamp.changed(clipped))
        stamp.clear()
        assertFalse(stamp.hasRecording)
        assertTrue(stamp.changed(moved))
    }
    @Test fun touchIsLocalBoundToOnePointerAndSettlesWithoutAnIdleLoop() {
        val p = PressLens()
        assertEquals(0f, p.amplitude(0), 0f)
        assertFalse(p.animating(0))
        p.down(7, 12f, 36f, 10)
        p.move(9, 99f, 125f)
        assertEquals(12f, p.x, 0f)
        p.move(7, 20f, 40f)
        assertEquals(20f, p.x, 0f)
        assertEquals(40f, p.y, 0f)
        assertEquals(1f, p.amplitude(160), 0f)
        assertFalse(p.animating(160)) // held: stable until another input
        p.release(9, 165)
        assertEquals(7, p.activePointer())
        p.release(7, 170)
        assertTrue(p.animating(200))
        assertEquals(0f, p.amplitude(450), 0f)
        assertFalse(p.animating(450))
        p.down(5, 2f, 7f, 451); p.cancel()
        assertEquals(-1, p.activePointer())
        assertEquals(0f, p.amplitude(500), 0f)
        assertFalse(p.animating(500))
    }
}
