package com.ciallo.hyperbackground.hook.targets.calendar

/** Convert from one window-space edge to two different local coordinate systems. */
internal object CalendarViewport {
    fun isOpaqueNeutral(alpha: Int, r: Int, g: Int, b: Int): Boolean {
        val lo = minOf(r, g, b); val hi = maxOf(r, g, b)
        return alpha >= 245 && hi - lo <= 8 && (lo >= 225 || hi <= 38)
    }

    fun sideMargin(nativeMargin: Int, density: Float): Int =
        nativeMargin.coerceIn((8f * density).toInt(), (12f * density).toInt())

    /** Native first and last date centers sit at half a column. Leave enough surrounding
     * glass for the actual selected pill and its refraction border, not event-card margins. */
    fun monthInset(nativeMargin: Int, pagerWidth: Int, selectionWidth: Int, density: Float): Int {
        val available = (pagerWidth / 7f - selectionWidth) / 2f - 2f * density
        return minOf(sideMargin(nativeMargin, density), available.toInt().coerceAtLeast(0))
    }

    // During native overlap, a single top surface owns the visible material. No timer/delay.
    fun monthOwnsTop(monthAlpha: Float, weekHeaderAlpha: Float): Boolean =
        monthAlpha > 0.001f && monthAlpha >= weekHeaderAlpha

    fun holidayMargin(native: Int, density: Float): Int =
        maxOf(native, kotlin.math.round(3f * density).toInt().coerceAtLeast(0))

    fun bottom(edgeInWindow: Int, originInWindow: Int, height: Int): Int =
        (edgeInWindow.toLong() - originInWindow).coerceIn(0L, height.coerceAtLeast(0).toLong()).toInt()

    fun visiblePage(left: Int, top: Int, right: Int, bottom: Int,
                    scrollX: Int, scrollY: Int, width: Int, height: Int): Boolean =
        width > 0 && height > 0 && right > left && bottom > top &&
            right > scrollX && left.toLong() < scrollX.toLong() + width &&
            bottom > scrollY && top.toLong() < scrollY.toLong() + height
}
