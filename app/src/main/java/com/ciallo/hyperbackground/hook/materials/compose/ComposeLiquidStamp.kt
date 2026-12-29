package com.ciallo.hyperbackground.hook.materials.compose

/** Last recorded input, not the last observed frame. No allocation on an idle check. */
internal class ComposeLiquidStamp {
    private var recorded = false
    private var x = 0
    private var y = 0
    private var w = 0
    private var h = 0
    private var viewportW = 0
    private var viewportH = 0
    private var revision = 0L
    private var active = false

    fun changed(x: Int, y: Int, w: Int, h: Int, vw: Int, vh: Int, source: Long, enabled: Boolean) =
        !recorded || this.x != x || this.y != y || this.w != w || this.h != h ||
            viewportW != vw || viewportH != vh || revision != source || active != enabled

    fun mark(x: Int, y: Int, w: Int, h: Int, vw: Int, vh: Int, source: Long, enabled: Boolean) {
        this.x = x; this.y = y; this.w = w; this.h = h
        viewportW = vw; viewportH = vh; revision = source; active = enabled; recorded = true
    }
}
