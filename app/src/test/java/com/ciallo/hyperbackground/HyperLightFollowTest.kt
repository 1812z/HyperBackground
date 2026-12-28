package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.appearance.*
import com.ciallo.hyperbackground.hook.materials.render.*
import org.junit.Assert.*
import org.junit.Test

class HyperLightFollowTest {
    @Test fun compatibilityMatchesReference() {
        assertFalse(HyperLightCompatibility.isSupportedVersion(null))
        assertFalse(HyperLightCompatibility.isSupportedVersion("1.2.4"))
        assertTrue(HyperLightCompatibility.isSupportedVersion("1.2.5"))
        assertTrue(HyperLightCompatibility.isSupportedVersion("2.0.0"))
    }

    @Test fun oldAndNewSettingsRoundTrip() {
        val light = SoftGlassParams(syncHyperLight = true, shapeEdgeWidth = 95.0)
        val original = SettingsAppearanceSettings(lightSoftGlass = light, darkSoftGlass = light.copy(syncHyperLight = false))
        val decoded = CardConfigCodec.decode(CardConfigCodec.encode(original))
        assertEquals(light, decoded.lightSoftGlass)
        assertFalse(decoded.darkSoftGlass.syncHyperLight)
        assertEquals(light, decodeSoftGlass(light.encodeSoftGlass()))
        val previous = light.encodeSoftGlass().split('|').take(17).joinToString("|")
        assertEquals(light.copy(syncHyperLight = false), decodeSoftGlass(previous))
    }

    @Test fun externalUsesOwnBaseMaskAndTintLayers() {
        val base = FloatArray(42).apply { this[19] = 90f; this[32] = 0f; this[14] = .6f; this[20] = 2f }
        val adjustments = FloatArray(42).apply { this[19] = 10f; this[32] = 2f; this[20] = 4f }
        val external = HyperLightSnapshot((1L shl 19) or (1L shl 32), adjustments, base, 150)
        val config = SoftGlassParams(syncHyperLight = true, shapeEdgeWidth = -30.0)
        val source = FloatArray(42).apply { this[19] = 72f }
        val shader = followedShader(source, config, external)
        assertEquals(180f, shader[19], 0f)
        assertEquals(2f, shader[32], 0f)
        assertEquals(2f, shader[20], 0f)
        assertEquals(.6f, shader[14], 0f)
        assertEquals(GlassRadii(75, 750), glassRadii(config, 2f, external))
        assertEquals(GlassRadii(70, 70), glassRadii(config, 2f, null))
        assertEquals(50.4f, followedShader(source, config, null)[19], .001f)
    }

    @Test fun malformedExternalSnapshotIsRejected() {
        assertTrue(runCatching { HyperLightSnapshot(-1L, FloatArray(42), FloatArray(42), 100) }.isFailure)
        assertTrue(runCatching { HyperLightSnapshot(0L, FloatArray(41), FloatArray(42), 100) }.isFailure)
        assertTrue(runCatching { HyperLightSnapshot(0L, FloatArray(42), FloatArray(42) { Float.NaN }, 100) }.isFailure)
        assertTrue(runCatching { HyperLightSnapshot(0L, FloatArray(42), FloatArray(42), 201) }.isFailure)
    }

    @Test fun balancedHyperLightSnapshotKeepsIlluminatingInteriorAndNativeBlurPair() {
        val base = floatArrayOf(.67f,.16f,.09f,0f,.24f,1.4f,-.02f,.3f,.6f,1f,.03f,1f,1f,1f,.1f,.2f,.3f,1f,1f,
            72f,3.8f,80f,800f,1.2f,1f,-.4f,.6f,-.8f,1.4f,.7f,.8f,1.15f,4f,2f,0f,0f,0f,0f,0f,0f,0f,0f)
        val offsets = FloatArray(42).apply {
            this[4]=-1f; this[5]=2f; this[6]=40f; this[7]=-10f; this[14]=-.57f; this[21]=.8f
            this[24]=-10f; this[28]=1f; this[33]=-10f; this[34]=.04f
        }
        val external = HyperLightSnapshot(137438938367L, offsets, base, 35)
        val config = SoftGlassParams(syncHyperLight = true)
        val shader = followedShader(FloatArray(42), config, external)
        assertEquals(.0943f, shader[14], .0001f)
        assertEquals(.2f, shader[15], 0f)
        assertEquals(.3f, shader[16], 0f)
        assertEquals(1f, shader[11], 0f)
        assertEquals(GlassRadii(18, 180), glassRadii(config, 3.5f, external))
    }

    @Test fun pendingApplyCannotReviveDisabledOrReplacedMaterial() {
        val pending = PendingGlassApplies<Any, Any>()
        val view = Any()
        val beforeDisable = Any()
        val afterEnable = Any()
        pending.replace(view, beforeDisable)
        assertTrue(pending.isCurrent(view, beforeDisable))
        pending.remove(view)
        assertFalse(pending.isCurrent(view, beforeDisable))
        pending.replace(view, afterEnable)
        assertFalse(pending.isCurrent(view, beforeDisable))
        assertTrue(pending.isCurrent(view, afterEnable))
    }
}
