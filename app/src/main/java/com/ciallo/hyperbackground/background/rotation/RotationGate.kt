package com.ciallo.hyperbackground.background.rotation

/** One request across all apps. Collapse rapid activity transitions into one rotation. */
internal class RotationGate {
    private var running = false
    private var lastStart = -1L

    fun run(now: Long, manual: Boolean, fetch: () -> String?): String? {
        synchronized(this) {
            if (running || (!manual && lastStart >= 0 && now - lastStart < 15_000L)) return null
            running = true
            lastStart = now
        }
        return try {
            fetch()
        } finally {
            synchronized(this) { running = false }
        }
    }
}
