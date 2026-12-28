package com.ciallo.hyperbackground.hook.targets.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarMorphGeometryTest {
    private val month = CalendarBounds(4, 45, 388, 460)
    private val week = CalendarBounds(0, 85, 392, 880)

    @Test fun weekContractsToMonthWithContinuousBounds() {
        val morph = CalendarMorphGeometry()
        assertEquals(week, morph.update(1, 0f, week, month))
        assertEquals(CalendarBounds(2, 65, 390, 670), morph.update(1, .5f, week, month))
        assertEquals(month, morph.update(1, 1f, week, month))
    }

    @Test fun reverseMidFlightStartsFromDisplayedGeometry() {
        val morph = CalendarMorphGeometry()
        morph.update(1, 0f, week, month)
        val shown = morph.update(1, .4f, week, month)
        assertEquals(shown, morph.update(2, .1f, month, week))
        assertEquals(week, morph.update(2, 1f, month, week))
    }

    @Test fun calendarFaceNeverExtendsIntoVisibleAgenda() {
        val morph = CalendarMorphGeometry()
        morph.update(1, 0f, week, month)
        val shown = morph.update(1, .5f, week, month, 512)
        assertTrue(shown.bottom <= 512)
        assertTrue(shown.valid)
    }

    @Test fun weekBoundsIncludeWeekdayHeading() {
        val heading = CalendarBounds(0, 85, 392, 124)
        val page = CalendarBounds(5, 124, 387, 880)
        assertEquals(week, heading.union(page))
    }
}