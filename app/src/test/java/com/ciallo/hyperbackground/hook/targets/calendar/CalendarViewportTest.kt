package com.ciallo.hyperbackground.hook.targets.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarViewportTest {
    @Test fun holidayCardsKeepNativePaddingAndSeparateMaterialEdges() {
        assertEquals(6, CalendarViewport.holidayMargin(0, 2f))
        assertEquals(10, CalendarViewport.holidayMargin(10, 2f))
        assertEquals(3, CalendarViewport.holidayMargin(0, 1f))
    }

    @Test fun edgeDoesNotIntersectNativeSelectedDate() {
        assertEquals(2, CalendarViewport.monthInset(12, 392, 48, 1f))
        assertEquals(0, CalendarViewport.monthInset(12, 336, 48, 1f))
        assertEquals(12, CalendarViewport.monthInset(12, 600, 48, 1f))
    }

    @Test fun transitionTopOwnershipSwitchesInEitherDirection() {
        assertTrue(CalendarViewport.monthOwnsTop(1f, 0f))
        assertFalse(CalendarViewport.monthOwnsTop(.4f, .6f))
        assertTrue(CalendarViewport.monthOwnsTop(.7f, .3f))
        assertFalse(CalendarViewport.monthOwnsTop(0f, 0f))
    }

    @Test fun monthAndWeekCardInsetsRespectNativeMarginsAndDensity() {
        assertEquals(20, CalendarViewport.sideMargin(20, 2f))
        assertEquals(16, CalendarViewport.sideMargin(0, 2f))
        assertEquals(24, CalendarViewport.sideMargin(40, 2f))
    }

    @Test fun monthPlateAndTranslatedDatesShareOnePhysicalEdge() {
        assertEquals(280, CalendarViewport.bottom(326, 46, 800))
        assertEquals(470, CalendarViewport.bottom(326, -144, 1000))
        assertEquals(326, 46 + 280)
        assertEquals(326, -144 + 470)
    }

    @Test fun interruptedCollapseNeverGrowsBeyondNativeBounds() {
        assertEquals(0, CalendarViewport.bottom(-8, 12, 900))
        assertEquals(450, CalendarViewport.bottom(886, 0, 450))
        assertEquals(0, CalendarViewport.bottom(480, 0, 0))
    }

    @Test fun pagerIntersectsBothPagesOnlyDuringTheSwipe() {
        fun visible(left: Int) = CalendarViewport.visiblePage(left, 0, left + 300, 800, 0, 0, 300, 800)
        assertFalse(visible(-300))
        assertTrue(visible(-150))
        assertTrue(visible(150))
        assertFalse(visible(300))
    }

    @Test fun opaqueNeutralOnlyAllowsBackingColors() {
        assertTrue(CalendarViewport.isOpaqueNeutral(255, 255, 255, 255))
        assertTrue(CalendarViewport.isOpaqueNeutral(255, 247, 247, 247))
        assertTrue(CalendarViewport.isOpaqueNeutral(255, 16, 16, 16))
        assertFalse(CalendarViewport.isOpaqueNeutral(40, 255, 255, 255))
        assertFalse(CalendarViewport.isOpaqueNeutral(255, 52, 130, 255))
        assertFalse(CalendarViewport.isOpaqueNeutral(255, 128, 128, 128))
    }

    @Test fun emptyOrDetachedPageDoesNotAllocateMaterial() {
        assertFalse(CalendarViewport.visiblePage(0, 0, 0, 0, 0, 0, 300, 800))
        assertFalse(CalendarViewport.visiblePage(0, 0, 300, 800, 0, 0, 0, 800))
    }
}