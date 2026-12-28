package com.ciallo.hyperbackground.hook.materials.topbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NativeFloatingOverrideTest {
    @Test fun latestNativeModeWinsAndIsReleasedExactlyOnce() {
        val pin = NativeFloatingOverride()
        assertNull(pin.restoreValue())
        pin.rememberRequest(-1)
        pin.rememberRequest(0)
        assertEquals(0, pin.restoreValue())
        assertNull(pin.restoreValue())
        pin.rememberRequest(1)
        assertEquals(1, pin.restoreValue())
        assertFalse(pin.hasOverride)
    }
}
