package com.ciallo.hyperbackground.hook.targets.securitycenter.appmanager

import com.ciallo.hyperbackground.hook.materials.render.NativeCornerOrder
import com.ciallo.hyperbackground.hook.materials.render.nativeCornerBits
import org.junit.Assert.assertEquals
import org.junit.Test

class SecurityManagerMaterialsTest {
    @Test fun r8FieldOrderIsResolvedFromTheRealOutlineAsTopScrollsOut() {
        val order = NativeCornerOrder()
        assertEquals(3, order.resolve(true, true) { 3 })
        // Here field A means bottom and field B means top; never assume declaration order.
        assertEquals(2, order.resolve(true, false) { 2 })
        assertEquals(1, order.resolve(false, true) { error("should use calibrated order") })
        assertEquals(2, order.resolve(true, false) { error("must not inspect twice") })
        assertEquals(0, order.resolve(false, false) { 0 })
    }

    @Test fun unknownNativeShapeIsNotRetriedEachFrameOrGivenInventedCorners() {
        val order = NativeCornerOrder()
        assertEquals(-1, order.resolve(true, false) { 3 })
        assertEquals(-1, order.resolve(true, false) { error("invalid must be cached") })
    }

    @Test fun distinguishesASquareLeadingEdgeFromRoundedEndsAndRejectsAsymmetry() {
        fun points(vararg pairs: Pair<Int,Int>) = pairs.flatMap { (x,y) ->
            listOf(0f,x.toFloat(),y.toFloat())
        }.toFloatArray()
        fun read(vararg pairs: Pair<Int,Int>) = nativeCornerBits(0f,0f,100f,60f,points(*pairs))
        assertEquals(2, read(0 to 0,100 to 0,100 to 50,90 to 60,10 to 60,0 to 50))
        assertEquals(3, read(10 to 0,90 to 0,100 to 10,100 to 50,90 to 60,10 to 60,0 to 50,0 to 10))
        assertEquals(-1, read(0 to 0,90 to 0,100 to 10,100 to 50,90 to 60,10 to 60,0 to 50))
    }
}
