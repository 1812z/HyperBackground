package com.ciallo.hyperbackground.hook.materials.liquid

import org.junit.Assert.*
import org.junit.Test

/** Shader routing and source contracts; actual HWUI/AGSL rasterization is a device test. */
class LensDispersionTest {
    @Test fun disabledOrNoRefractionUsesExactOriginalProgram() {
        for (strength in listOf(Int.MIN_VALUE,-1,0)) for (refraction in listOf(0,55,100)) {
            assertSame(LENS_SHADER,liquidLensShaderSource(false,false,strength,refraction))
            assertSame(LENS_FULL_BACKDROP_SHADER,liquidLensShaderSource(false,true,strength,refraction))
            assertSame(BLURRED_LENS_SHADER,liquidLensShaderSource(true,true,strength,refraction))
        }
        assertSame(LENS_SHADER,liquidLensShaderSource(false,false,100,0))
        assertSame(LENS_FULL_BACKDROP_SHADER,liquidLensShaderSource(false,true,100,0))
        assertSame(BLURRED_LENS_SHADER,liquidLensShaderSource(true,false,100,0))
        for (legacy in listOf(LENS_SHADER,LENS_FULL_BACKDROP_SHADER,BLURRED_LENS_SHADER))
            assertFalse(legacy.contains("dispersionPx"))
    }

    @Test fun strengthClampedAndScaledInPhysicalPixels() {
        assertFalse(lensDispersionEnabled(-30,100))
        assertFalse(lensDispersionEnabled(30,0))
        assertTrue(lensDispersionEnabled(1,1))
        assertEquals(0f,lensDispersionPixels(0,3f),0f)
        assertEquals(12f,lensDispersionPixels(50,3f),.0001f)
        assertEquals(24f,lensDispersionPixels(100,3f),.0001f)
        assertEquals(24f,lensDispersionPixels(Int.MAX_VALUE,3f),.0001f)
        assertEquals(.24f,lensDispersionPixels(1,3f),.0001f)
        assertEquals(0f,lensDispersionPixels(100,Float.NaN),0f)
        assertEquals(0f,lensDispersionPixels(100,-2f),0f)
    }

    @Test fun nonzeroProgramsKeepOriginalCentreAndBlendSemantics() {
        assertSame(DISPERSIVE_LENS_SHADER,liquidLensShaderSource(false,false,50,55))
        assertSame(FULL_DISPERSIVE_LENS_SHADER,liquidLensShaderSource(false,true,50,55))
        assertSame(BLURRED_DISPERSIVE_LENS_SHADER,liquidLensShaderSource(true,true,50,55))
        for (shader in listOf(DISPERSIVE_LENS_SHADER,FULL_DISPERSIVE_LENS_SHADER,BLURRED_DISPERSIVE_LENS_SHADER)) {
            // Edge-only separation, early exact source sample in the centre.
            assertTrue(shader.contains("dispersionPx * amount * smoothstep(.015, .50, rim)"))
            assertTrue(shader.contains("if (spread <= .001) return sampleBackdrop(base)"))
            // Keep motion and spectral rays within the existing warp bound and source viewport.
            assertTrue(shader.contains("boundedRay(off + chroma), lo, hi"))
            assertTrue(shader.contains("boundedRay(off - chroma), lo, hi"))
            // Principal ray alpha and correct premultiplication for transparent wallpaper.
            assertTrue(shader.contains("float a = clamp(float(greenRay.a), 0.0, 1.0)"))
            assertTrue(shader.contains("redRay.a > .0001 ? float(redRay.r) / float(redRay.a) : centerRgb.r"))
            assertTrue(shader.contains("blueRay.a > .0001 ? float(blueRay.b) / float(blueRay.a) : centerRgb.b"))
            assertTrue(shader.contains("half4(half3(straight * a), half(a))"))
        }
        assertTrue(DISPERSIVE_LENS_SHADER.contains("return separatedBackdrop(p, off, rim) * half(mixWeight)"))
        assertTrue(FULL_DISPERSIVE_LENS_SHADER.contains("return separatedBackdrop(p, off, rim);"))
        assertTrue(BLURRED_DISPERSIVE_LENS_SHADER.contains("return softened(p);"))
    }
}
