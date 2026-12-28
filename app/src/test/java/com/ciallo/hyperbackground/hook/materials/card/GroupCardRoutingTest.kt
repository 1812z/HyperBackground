package com.ciallo.hyperbackground.hook.materials.card

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Structural routing must accept OEM method renames without taking over unrelated decorations. */
class GroupCardRoutingTest {
    private class Adapter
    private abstract class Recycler : View(null) {
        abstract fun getAdapter(): Adapter
    }

    @Suppress("UNUSED_PARAMETER")
    private open class Drawing {
        fun vendorDraw(c: Canvas, v: Recycler, a: Adapter) = Unit
    }

    @Suppress("UNUSED_PARAMETER")
    private class Group : Drawing() {
        fun vendorClip(c: Canvas, rect: RectF, path: Path, fill: Drawable) = Unit
    }

    @Suppress("UNUSED_PARAMETER")
    private class OrdinaryDecoration : Drawing() {
        fun vendorClip(c: Canvas, rect: RectF, path: Path, fill: Int) = Unit
    }

    @Test fun inheritedDrawAndExactClipSignatureRouteToGroupRenderer() {
        assertTrue(GroupCardHooks.isGroupDecoration(Group::class.java))
    }

    @Test fun unrelatedFillTypeDoesNotClaimTheDecoration() {
        assertFalse(GroupCardHooks.isGroupDecoration(OrdinaryDecoration::class.java))
        assertFalse(GroupCardHooks.isGroupDecoration(Drawing::class.java))
    }
}
