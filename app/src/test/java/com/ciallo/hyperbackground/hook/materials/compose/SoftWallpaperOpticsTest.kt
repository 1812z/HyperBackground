package com.ciallo.hyperbackground.hook.materials.compose

import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSnapshot
import org.junit.Assert.*
import org.junit.Test

class SoftWallpaperOpticsTest {
    @Test fun manualBlurTintAndHighlightAreIndependent() {
        val p = SoftGlassParams(blurRadiusDp = 36, highlight = true, blendColorArgb = 0x80402010.toInt())
        val on = SoftWallpaperOptics.from(p,2f,0xffffffff.toInt(),null)
        val off = SoftWallpaperOptics.from(p.copy(highlight=false),2f,0xffffffff.toInt(),null)
        assertEquals(72f,on.blur,.001f)
        assertEquals(on.blur,off.blur,.001f)
        assertArrayEquals(on.tint,off.tint,0f)
        assertEquals(64f/255f,on.tint[0],.001f)
        assertTrue(on.reflection > 0f)
        assertEquals(0f,off.reflection,0f)
    }

    @Test fun validatedHyperLightSnapshotSuppliesBlurAndTintWithoutWindowRenderer() {
        val native = FloatArray(42).apply { this[11]=.2f; this[12]=.3f; this[13]=.4f; this[14]=.5f }
        val ext = HyperLightSnapshot(0L,FloatArray(42),native,150)
        val optics = SoftWallpaperOptics.from(SoftGlassParams(syncHyperLight=true),2f,0,ext)
        assertEquals(75f,optics.blur,0f)
        assertArrayEquals(floatArrayOf(.2f,.3f,.4f,.5f),optics.tint,0f)
    }
}
