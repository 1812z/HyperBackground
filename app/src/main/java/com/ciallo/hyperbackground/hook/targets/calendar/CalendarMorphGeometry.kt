package com.ciallo.hyperbackground.hook.targets.calendar

internal data class CalendarBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val valid get() = right > left && bottom > top
    fun union(other: CalendarBounds) = CalendarBounds(minOf(left, other.left), minOf(top, other.top),
        maxOf(right, other.right), maxOf(bottom, other.bottom))
    fun offsetY(y: Int) = copy(top = top + y, bottom = bottom + y)
    fun capBottom(boundary: Int?) = if (boundary == null) this else copy(bottom = minOf(bottom, boundary))
    fun lerp(other: CalendarBounds, progress: Float): CalendarBounds {
        val f = progress.coerceIn(0f, 1f)
        fun mix(a: Int, b: Int) = kotlin.math.round(a + (b - a) * f).toInt()
        return CalendarBounds(mix(left, other.left), mix(top, other.top), mix(right, other.right), mix(bottom, other.bottom))
    }
}

/** One geometry segment per real native animator. Rapid reversal starts at the exact
 * currently shown envelope, without restarting from either previous stable endpoint. */
internal class CalendarMorphGeometry {
    private var token = -1L
    private var start: CalendarBounds? = null
    private var startFraction = 0f
    var current: CalendarBounds? = null
        private set

    fun update(epoch: Long, fraction: Float, from: CalendarBounds, target: CalendarBounds,
               eventLimit: Int? = null): CalendarBounds {
        if (token != epoch || start == null) {
            token = epoch
            start = current ?: from
            startFraction = fraction.coerceIn(0f, 1f)
        }
        val remaining = 1f - startFraction
        val t = if (remaining < 0.0001f) 1f else ((fraction - startFraction) / remaining).coerceIn(0f, 1f)
        val value = (start ?: from).lerp(target, t).capBottom(eventLimit)
        current = value
        return value
    }

    fun reset() { token = -1L; start = null; current = null; startFraction = 0f }
}
