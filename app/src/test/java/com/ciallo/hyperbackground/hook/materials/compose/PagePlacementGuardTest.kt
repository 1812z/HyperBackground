package com.ciallo.hyperbackground.hook.materials.compose

import java.lang.reflect.InvocationTargetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PagePlacementGuardTest {
    @Test fun detachedNodeNeverReadsCoordinates() {
        var invoked = false
        val result = PagePlacementGuard.read({false}) { invoked=true; 42 }
        assertNull(result)
        assertFalse(invoked)
    }
    @Test fun checkedReflectionFailureDoesNotEscapeAfterAttachmentRace() {
        val result = PagePlacementGuard.read<Int>({true}) {
            throw InvocationTargetException(IllegalStateException("LayoutCoordinate operations are only valid when isAttached is true"))
        }
        assertNull(result)
    }
    @Test fun failingAttachmentGetterAlsoFailsClosed() {
        assertNull(PagePlacementGuard.read<Int>({throw IllegalStateException("detached")}) { 42 })
    }
    @Test fun attachedCoordinatesRemainUsable() {
        assertEquals(42, PagePlacementGuard.read({true}) { 42 })
    }
}
