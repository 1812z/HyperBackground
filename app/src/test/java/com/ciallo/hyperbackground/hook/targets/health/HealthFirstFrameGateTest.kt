package com.ciallo.hyperbackground.hook.targets.health

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthFirstFrameGateTest {
    @Test fun commitDispatchesExactlyOnce() {
        val gate = HealthFirstFrameGate<Any>()
        var count = 0
        val ready = gate.bind(Any()) { count++ }
        assertEquals(0, count)
        ready()
        ready()
        assertEquals(1, count)
    }

    @Test fun staleOrClosedLayerCannotClearCurrentPage() {
        val gate = HealthFirstFrameGate<Any>()
        var count = 0
        val stale = gate.bind(Any()) { count += 50 }
        val current = gate.bind(Any()) { count++ }
        stale()
        current()
        gate.clear()
        current()
        stale()
        assertEquals(1, count)
    }
}