package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.hook.materials.liquid.OverlayBackdropOrder
import org.junit.Assert.*
import org.junit.Test

class OverlayBackdropOrderTest {
    @Test fun requiresIdenticalRootAndSameNonNullToken() {
        val root = Any(); val token = Any()
        assertTrue(OverlayBackdropOrder.sameWindow(root,root,token,token))
        assertFalse(OverlayBackdropOrder.sameWindow(root,Any(),token,token))
        assertFalse(OverlayBackdropOrder.sameWindow(root,root,token,Any()))
        assertFalse(OverlayBackdropOrder.sameWindow(root,root,null,null))
    }

    @Test fun physicalIndexDrawingOrderAndElevationMustAllAgree() {
        assertTrue(OverlayBackdropOrder.behind(0,2,0,2,0f,0f))
        assertTrue(OverlayBackdropOrder.behind(0,2,0,2,0f,4f))
        assertFalse(OverlayBackdropOrder.behind(2,0,0,2,0f,4f))
        assertFalse(OverlayBackdropOrder.behind(0,2,2,0,0f,4f))
        assertFalse(OverlayBackdropOrder.behind(0,2,0,2,8f,4f))
        assertFalse(OverlayBackdropOrder.behind(0,2,0,2,Float.NaN,4f))
        assertFalse(OverlayBackdropOrder.behind(0,2,-1,2,0f,4f))
    }

    @Test fun refusesMultipleDistinctEligibleImages() {
        val image = Any()
        assertFalse(OverlayBackdropOrder.ambiguous(null,image))
        assertFalse(OverlayBackdropOrder.ambiguous(image,image))
        assertTrue(OverlayBackdropOrder.ambiguous(image,Any()))
    }
}
