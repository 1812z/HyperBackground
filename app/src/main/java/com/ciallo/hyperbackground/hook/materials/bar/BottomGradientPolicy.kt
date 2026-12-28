package com.ciallo.hyperbackground.hook.materials.bar

/** Clear wins for legacy imports containing both flags. A failed blur never hides the native bar. */
internal object BottomGradientPolicy {
    fun hideNative(clear: Boolean, gradient: Boolean, installed: Boolean) = clear || gradient && installed
}
