package com.ciallo.hyperbackground.ui.components

import com.ciallo.hyperbackground.ui.components.NavigationBackDispatch.Exit
import org.junit.Assert.*
import org.junit.Test

class NavigationBackDispatchTest {
    @Test fun zeroProgressReturnAfterRecentsUsesOneVisibilityExit() {
        val state = NavigationBackDispatch().apply { update(true) }
        val token = state.begin()
        assertEquals(Exit.Visibility, state.complete(token, hadProgress = false))
        assertEquals(Exit.Ignore, state.complete(token, hadProgress = true))
        assertNull(state.begin())
    }

    @Test fun gestureOwnsExitWithoutOrdinaryPopReplay() {
        val state = NavigationBackDispatch().apply { update(true) }
        val token = state.begin()
        assertEquals(Exit.Predictive, state.complete(token, true))
        assertEquals(Exit.Ignore, state.complete(state.begin(), false))
    }

    @Test fun replacedOrClosedRouteCannotConsumeStaleCompletion() {
        val state = NavigationBackDispatch().apply { update(true) }
        val old = state.begin()
        state.update(false) // Toolbar dismissed the page, or a child took over.
        assertFalse(state.accepts(old))
        state.update(true)
        val fresh = state.begin()
        assertEquals(Exit.Ignore, state.complete(old, false))
        assertEquals(Exit.Visibility, state.complete(fresh, false))
    }

    @Test fun interruptedGestureDoesNotConsumeSubsequentBack() {
        val state = NavigationBackDispatch().apply { update(true) }
        val cancelled = state.begin()
        val next = state.begin()
        assertEquals(Exit.Ignore, state.complete(cancelled, true))
        assertEquals(Exit.Predictive, state.complete(next, true))
        state.interrupted(next) // Interrupted before dismissal.
        assertEquals(Exit.Visibility, state.complete(state.begin(), false))
    }
}
