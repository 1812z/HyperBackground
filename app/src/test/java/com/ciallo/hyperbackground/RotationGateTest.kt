package com.ciallo.hyperbackground

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.rotation.RotationGate
import com.ciallo.hyperbackground.background.rotation.RandomPageInterval

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

    @Test fun pageIntervalUsesDurableLastAttemptAndPublicationAcrossProcesses() {
        val start = 100_000L
        for (minutes in RandomPageInterval.minutes) {
            val elapsed = minutes * 60_000L
            assertFalse(RandomPageInterval.permits(start + elapsed - 1L, start, -1L, minutes))
            assertFalse(RandomPageInterval.permits(start + elapsed - 1L, -1L, start, minutes))
            assertTrue(RandomPageInterval.permits(start + elapsed, start, start, minutes))
        }
        assertTrue(RandomPageInterval.permits(start, -1L, -1L, 1))
        assertTrue(RandomPageInterval.permits(start, start + 1L, -1L, 1))
        assertFalse(RandomPageInterval.permits(start + 59_999L, start, -1L, -7))
        assertFalse(RandomPageInterval.permits(start + 60_000L, start, start + 1L, 1))
    }

    @Test fun blockedPageDoesNotResetGateAndManualRefreshBypassesPagePredicate() {
        val gate = RotationGate()
        var calls = 0
        val fetch = { calls++; null }
        gate.run(0L, false, canStart = { false }, fetch = fetch)
        assertEquals(0, calls)
        gate.run(1L, false, canStart = { true }, fetch = fetch)
        gate.run(2L, true, fetch)
        assertEquals(2, calls)
    }

    @Test fun inFlightReservationIsVisibleAndWaitingWorkerReceivesCompletion() {
        val gate = RotationGate()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val waiterStarted = CountDownLatch(1)
        val finishedWaiting = CountDownLatch(1)
        val rotation = Thread {
            gate.run(100L, false, canStart = {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }) { null }
        }
        val waiter = Thread {
            waiterStarted.countDown()
            gate.awaitIdle()
            finishedWaiting.countDown()
        }
        rotation.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(gate.isRunning())
            waiter.start()
            assertTrue(waiterStarted.await(5, TimeUnit.SECONDS))
            assertFalse(finishedWaiting.await(100, TimeUnit.MILLISECONDS))
            gate.run(200L, true) { fail("parallel rotation"); null }
        } finally {
            release.countDown()
            rotation.join(5000L)
            waiter.join(5000L)
        }
        assertFalse(gate.isRunning())
        assertEquals(0L, finishedWaiting.count)
    }

    @Test fun validatePackageMediaNames() {
        assertTrue(BackgroundContract.isAppSlot("app_com.android.settings"))
        assertFalse(BackgroundContract.isAppSlot("app_../settings"))
        assertFalse(BackgroundContract.isAppSlot("app_com..settings"))
        assertFalse(BackgroundContract.isAppSlot("app_com.android/settings"))
    }
}
