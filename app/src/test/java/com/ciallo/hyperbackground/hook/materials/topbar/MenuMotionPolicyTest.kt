package com.ciallo.hyperbackground.hook.materials.topbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MenuMotionPolicyTest {
    private open class Menu {
        fun a(floating: Boolean, light: Boolean, material: Boolean) = Unit
        fun b(floating: Boolean, light: Boolean) = Unit
    }
    private class Ambiguous : Menu() {
        fun c(first: Boolean, second: Boolean, third: Boolean) = Unit
    }

    @Test fun identifiesOneSetterWithoutDependingOnItsR8Name() {
        assertEquals("a", MenuMotionPolicy.floatingSetter(Menu::class.java.declaredMethods.toList())?.name)
        assertNull(MenuMotionPolicy.floatingSetter(Menu::class.java.declaredMethods.toList() +
            Ambiguous::class.java.declaredMethods.toList()))
    }

    @Test fun keepsNativeGlassFadeInsteadOfReplacingEveryFrameWithRestingOpacity() {
        assertEquals(.6f, MenuMotionPolicy.glassOpacity(.6f, 1f), 0f)
        assertEquals(.3f, MenuMotionPolicy.glassOpacity(.6f, .5f), 0f)
        assertEquals(0f, MenuMotionPolicy.glassOpacity(.6f, 0f), 0f)
    }

    @Test fun reversesNativeProgressForHidingAndYieldsDuringAppearanceTransfer() {
        assertEquals(.25f, MenuMotionPolicy.opacity(true, true, .25f), 0f)
        assertEquals(.75f, MenuMotionPolicy.opacity(true, false, .25f), 0f)
        assertEquals(0f, MenuMotionPolicy.opacity(false, true, .5f), 0f)
        assertEquals(1f, MenuMotionPolicy.opacity(true, true, null), 0f)
        assertEquals(0f, MenuMotionPolicy.opacity(true, false, null), 0f)
    }
}
