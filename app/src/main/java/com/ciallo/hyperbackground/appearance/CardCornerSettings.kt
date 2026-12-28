package com.ciallo.hyperbackground.appearance

/** A geometry preference, independent of the optical radii in a glass shader. */
data class CardCornerSettings(
    val enabled: Boolean = false,
    val radiusDp: Int = DEFAULT_DP,
) {
    companion object {
        const val MIN_DP = 0
        const val MAX_DP = 40
        const val DEFAULT_DP = 20
        const val KEEP_NATIVE = -1f
    }

    fun normalized(): CardCornerSettings =
        if (radiusDp in MIN_DP..MAX_DP) this else copy(radiusDp = radiusDp.coerceIn(MIN_DP, MAX_DP))

    /**
     * KEEP_NATIVE means keep the host's path untouched; zero means an explicitly square corner.
     * A clipped group with only one real end can spend its full visible height on that end.
     * Callers keep the other end square and must not infer group boundaries from row positions.
     */
    fun resolvePx(
        density: Float,
        width: Float,
        height: Float,
        shapeKnown: Boolean,
        topRounded: Boolean = true,
        bottomRounded: Boolean = true,
    ): Float {
        if (!enabled || !shapeKnown || !density.isFinite() || density <= 0f ||
            !width.isFinite() || width <= 0f || !height.isFinite() || height <= 0f
        ) return KEEP_NATIVE
        if (!topRounded && !bottomRounded) return 0f
        val verticalLimit = if (topRounded && bottomRounded) height / 2f else height
        return minOf(radiusDp.coerceIn(MIN_DP, MAX_DP) * density, width / 2f, verticalLimit)
    }
}