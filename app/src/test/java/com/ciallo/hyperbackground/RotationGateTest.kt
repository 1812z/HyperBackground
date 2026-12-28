package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.rotation.RotationGate

import org.junit.Assert.*
import org.junit.Test

class RotationGateTest {
    @Test fun collapseBurstWhileAllowingManualRefresh() {
        val gate = RotationGate()
        var calls = 0
        val fetch = { calls++; null }
        gate.run(0, false, fetch)
        gate.run(14999, false, fetch)
        assertEquals(1, calls)
        gate.run(15000, false, fetch)
        gate.run(15001, true, fetch)
        assertEquals(3, calls)
    }

    @Test fun exclusionAndFailureRecovery() {
        val gate = RotationGate()
        runCatching {
            gate.run(0, false) {
                gate.run(16000, true) { fail("parallel rotation"); null }
                error("failed")
            }
        }.onFailure { assertEquals("failed", it.message) }
        assertEquals("retry", gate.run(17000, false) { "retry" })
    }

    @Test fun validatePackageMediaNames() {
        assertTrue(BackgroundContract.isAppSlot("app_com.android.settings"))
        assertFalse(BackgroundContract.isAppSlot("app_../settings"))
        assertFalse(BackgroundContract.isAppSlot("app_com..settings"))
        assertFalse(BackgroundContract.isAppSlot("app_com.android/settings"))
    }
}
