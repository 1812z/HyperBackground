package com.ciallo.hyperbackground.hook.materials.liquid

/** One active pointer. Rest and a fully held lens schedule no further frames. */
internal class PressLens {
    private var pointer = -1
    private var began = 0L
    private var end = -1L
    private var atRelease = 0f
    var x = 0f; private set
    var y = 0f; private set
    fun down(id: Int, px: Float, py: Float, now: Long) {
        pointer = id; x = px; y = py; began = now; end = -1
    }
    fun move(id: Int, px: Float, py: Float) { if (pointer == id) { x = px; y = py } }
    fun release(id: Int, now: Long) {
        if (pointer < 0 || pointer != id) return
        atRelease = amplitude(now); end = now; pointer = -1
    }
    fun cancel() { pointer = -1; end = -1; atRelease = 0f }
    fun activePointer() = pointer
    fun amplitude(now: Long): Float = when {
        pointer >= 0 -> ease((now - began) / 140f)
        end >= 0 -> atRelease * (1f - ease((now - end) / 230f))
        else -> 0f
    }
    fun animating(now: Long) = if (pointer >= 0) now - began < 140 else end >= 0 && now - end < 230 && atRelease > 0f
    private fun ease(value: Float): Float = value.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
}
