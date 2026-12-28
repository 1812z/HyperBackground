package com.ciallo.hyperbackground.background.rotation

/** One request across all apps. Collapse rapid activity transitions into one rotation. */
internal class RotationGate {
    private val lock = Object()
    @Volatile private var running = false
    private var lastStart = -1L

    fun isRunning(): Boolean = running

    /** Used by the UI's background worker when a shared request has already been reserved. */
    fun awaitIdle() {
        synchronized(lock) {
            while (running) lock.wait()
        }
    }

    fun run(now: Long, manual: Boolean, fetch: () -> String?): String? =
        run(now, manual, canStart = { true }, fetch = fetch)

    fun run(now: Long, manual: Boolean, canStart: () -> Boolean, fetch: () -> String?): String? {
        synchronized(lock) {
            if (running || (!manual && lastStart >= 0 && now - lastStart < 15_000L)) return null
            // Reserve before doing persistent IO, so a cold-start UI can see this request in flight.
            running = true
        }
        return try {
            if (!canStart()) null
            else {
                synchronized(lock) { lastStart = now }
                fetch()
            }
        } finally {
            synchronized(lock) {
                running = false
                lock.notifyAll()
            }
        }
    }
}
