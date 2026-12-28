package com.ciallo.hyperbackground.hook.targets.health

/** A detached/replaced media view must never trigger the current page cleanup. */
internal class HealthFirstFrameGate<T : Any> {
    private var current: T? = null
    private var committed = false
    fun bind(owner: T, ready: () -> Unit): () -> Unit {
        current = owner
        committed = false
        return {
            if (current === owner && !committed) {
                committed = true
                ready()
            }
        }
    }
    fun clear() {
        current = null
        committed = false
    }
}