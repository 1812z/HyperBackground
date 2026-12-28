package com.ciallo.hyperbackground.hook.materials.topbar

/** The latest host request wins, including a request made while the visible state was pinned. */
internal class NativeFloatingOverride {
    private var requested: Int? = null

    val hasOverride: Boolean get() = requested != null

    fun rememberRequest(value: Int) { requested = value }

    fun restoreValue(): Int? = requested.also { requested = null }
}
