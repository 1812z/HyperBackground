package com.ciallo.hyperbackground.ui.navigation

import org.junit.Assert.*
import org.junit.Test

class RouteStackTest {
    @Test fun repeatedAndLateClicksCannotPushFromTheBackground() {
        val one = RouteStack().push(null, "one")
        assertSame(one, one.push(null, "one"))
        assertSame(one, one.push(null, "two"))
        val two = one.push(one.entries.last().id, "two")
        assertEquals(listOf("one", "two"), two.entries.map { it.route })
        assertSame(two, two.pop(one.entries.last().id))
    }

    @Test fun reopenDuringExitOwnsAFreshEnterAndRejectsStaleBack() {
        val first = RouteStack().push(null, "A")
        val old = first.entries.single()
        for (destination in listOf("A", "B")) {
            val reopened = first.pop(old.id).push(null, destination)
            val current = reopened.entries.single()
            assertNotEquals(old.id, current.id)
            assertFalse(current.restored)
            assertSame(reopened, reopened.pop(old.id))
            assertSame(reopened, reopened.push(old.id, "nested"))
        }
    }

    @Test fun restoredPathIsSettledButNextVisitStillEnters() {
        val restored = RouteStack.restore(listOf("one", "two"))
        assertTrue(restored.entries.all { it.restored })
        val old = restored.entries.last().id
        val one = restored.pop(old)
        val next = one.push(one.entries.last().id, "two")
        assertFalse(next.entries.last().restored)
        assertNotEquals(old, next.entries.last().id)
    }
}
