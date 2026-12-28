package com.ciallo.hyperbackground.hook.targets.calculator

/** The native Bionics renderer treats an exact circle differently from a rounded rectangle. */
internal object CalculatorGlassGeometry {
    fun needsCircleGuard(width: Int, height: Int, requested: Float): Boolean =
        width > 0 && width == height && requested >= width / 2f

    fun radius(width: Int, height: Int, requested: Float): Float {
        val maximum = minOf(width, height).coerceAtLeast(0) / 2f
        val normal = requested.coerceIn(0f, maximum)
        // On the affected renderer, a 156x156 / R78 outline produced only Gaussian
        // blur and an empty native MiGlass clip; 157x156 / R78 rendered real glass.
        // The controlled GPU test confirmed R77 also restores real glass on 156x156.
        // Avoid just the degenerate circle by one physical pixel; never change layout
        // bounds or the user's non-maximal custom corner radius.
        return if (needsCircleGuard(width, height, requested)) (maximum - 1f).coerceAtLeast(0f) else normal
    }
}
